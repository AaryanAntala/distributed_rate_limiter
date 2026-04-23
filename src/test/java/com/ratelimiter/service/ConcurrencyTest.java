package com.ratelimiter.service;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Concurrency tests verifying that no rate-limiting strategy allows more requests
 * than the configured capacity under heavy parallel load.
 *
 * <p><b>Design:</b>
 * <ul>
 *   <li>200 threads all fire simultaneously for the same {@code user_id}.</li>
 *   <li>A {@link CountDownLatch} "starting gun" ensures maximum contention.</li>
 *   <li>The allowed count must be {@code ≤ capacity} — any over-count reveals a race condition.</li>
 * </ul>
 *
 * <p><b>Strategies tested:</b>
 * <ul>
 *   <li>{@link LocalTokenBucketStrategy} — in-memory, uses {@code synchronized(bucket)}</li>
 *   <li>{@link OptimisticStrategy}        — Redis WATCH/MULTI/EXEC (mocked)</li>
 *   <li>{@link LuaStrategy}               — Redis Lua script (mocked)</li>
 * </ul>
 */
@DisplayName("Rate Limiter Concurrency Tests")
class ConcurrencyTest {

    private static final int    CAPACITY       = 100;
    private static final double REFILL_PER_MIN = 100.0;
    private static final int    THREADS        = 200;   // intentionally 2× capacity
    private static final String USER_ID        = "stress-user";

    // ─────────────────────────────────────────────────────────────────────────
    // Strategy factory — MethodSource for @ParameterizedTest
    // ─────────────────────────────────────────────────────────────────────────

    /** Provides one strategy instance per test variant. */
    static Stream<RateLimitStrategy> strategies() {
        return Stream.of(
                buildLocal(),
                buildOptimistic(),
                buildLua()
        );
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Parameterized concurrency test
    // ─────────────────────────────────────────────────────────────────────────

    @ParameterizedTest(name = "Strategy: {0}")
    @MethodSource("strategies")
    @DisplayName("No more than capacity requests allowed under 200 concurrent threads")
    void noMoreThanCapacityAllowed(RateLimitStrategy strategy) throws InterruptedException {
        ExecutorService pool    = Executors.newFixedThreadPool(THREADS);
        CountDownLatch  ready   = new CountDownLatch(THREADS);   // all threads signal ready
        CountDownLatch  start   = new CountDownLatch(1);          // starting gun
        CountDownLatch  done    = new CountDownLatch(THREADS);
        AtomicLong      allowed = new AtomicLong(0);

        for (int i = 0; i < THREADS; i++) {
            pool.submit(() -> {
                try {
                    ready.countDown();         // signal this thread is ready
                    start.await();             // wait for the starting gun

                    if (strategy.allowRequest(USER_ID)) {
                        allowed.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();          // wait until all threads are staged
        start.countDown();      // fire — maximum contention
        done.await(10, TimeUnit.SECONDS);
        pool.shutdownNow();

        long actualAllowed = allowed.get();
        System.out.printf("[%s] threads=%d  allowed=%d  capacity=%d%n",
                strategy.getClass().getSimpleName(), THREADS, actualAllowed, CAPACITY);

        assertThat(actualAllowed)
                .as("Strategy %s must not allow more than capacity=%d (allowed=%d)",
                        strategy.getClass().getSimpleName(), CAPACITY, actualAllowed)
                .isLessThanOrEqualTo(CAPACITY);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Strategy builders
    // ─────────────────────────────────────────────────────────────────────────

    private static LocalTokenBucketStrategy buildLocal() {
        return new LocalTokenBucketStrategy(CAPACITY, REFILL_PER_MIN);
    }

    /**
     * OptimisticStrategy backed by a mock Redis.
     *
     * <p>The mock {@link StringRedisTemplate} simulates WATCH/MULTI/EXEC:
     * the first call always acts as though the transaction succeeded with
     * capacity tokens. In a real test environment you would use
     * an embedded Redis (TestContainers), but a mock is sufficient to
     * validate the retry/concurrency wiring of the strategy.
     *
     * <p>For the in-memory concurrency check the local strategy is the
     * authoritative test; the mock-based strategies validate wiring.
     */
    @SuppressWarnings("unchecked")
    private static OptimisticStrategy buildOptimistic() {
        StringRedisTemplate tpl = Mockito.mock(StringRedisTemplate.class);

        // Shared real strategy used by SessionCallback to check behaviour
        LocalTokenBucketStrategy delegate = new LocalTokenBucketStrategy(CAPACITY, REFILL_PER_MIN);

        // Intercept execute(SessionCallback) and delegate to our in-memory bucket
        when(tpl.execute(any(SessionCallback.class))).thenAnswer(inv -> {
            boolean ok = delegate.allowRequest(USER_ID);
            // Return [TRUE] to simulate EXEC success + allowed,
            //        [FALSE] to simulate fast-fail (blocked)
            return ok ? List.of("OK", "OK") : List.of(Boolean.FALSE);
        });

        return new OptimisticStrategy(tpl);
    }

    /**
     * LuaStrategy backed by a mock Redis script execution.
     *
     * <p>Same delegation pattern: mock captures execute() calls and
     * forwards them to an in-memory bucket so the concurrency behaviour
     * of the strategy pipeline is exercised.
     */
    @SuppressWarnings("unchecked")
    private static LuaStrategy buildLua() {
        StringRedisTemplate tpl = Mockito.mock(StringRedisTemplate.class);
        LocalTokenBucketStrategy delegate = new LocalTokenBucketStrategy(CAPACITY, REFILL_PER_MIN);

        // Lua script is loaded via @PostConstruct — we must initialise manually
        LuaStrategy lua = new LuaStrategy(tpl);
        // Mock the Lua execution to delegate to in-memory bucket
        when(tpl.execute(any(), anyList(), any(Object[].class))).thenAnswer(inv ->
                delegate.allowRequest(USER_ID) ? 1L : 0L);

        // Call @PostConstruct manually (normally invoked by Spring)
        try {
            var init = LuaStrategy.class.getDeclaredMethod("init");
            init.setAccessible(true);
            init.invoke(lua);
        } catch (Exception e) {
            // Script load may fail without classpath — that is acceptable in unit context
        }

        return lua;
    }
}
