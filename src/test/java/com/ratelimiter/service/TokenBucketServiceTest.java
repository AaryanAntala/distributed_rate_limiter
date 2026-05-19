package com.ratelimiter.service;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Field;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for the Token Bucket algorithm logic as implemented in
 * {@link LocalTokenBucketStrategy}.
 *
 * <p>Tests run entirely in-memory — no Spring context, no Redis.
 * Capacity = 5, refill rate = 5/min to keep numbers small and deterministic.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Token Bucket Logic Tests")
class TokenBucketServiceTest {

    /** Small capacity so we can exhaust it quickly in tests. */
    private static final double CAPACITY = 5.0;

    /** 5 tokens per minute = 1 token per 12 seconds. */
    private static final double REFILL_RATE_PER_MINUTE = 5.0;

    private LocalTokenBucketStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new LocalTokenBucketStrategy(CAPACITY, REFILL_RATE_PER_MINUTE);
    }

    /** Helper: extracts the boolean allowed flag from a result. */
    private boolean isAllowed(String userId) {
        return strategy.allowRequest(userId).allowed();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. Initial request allowed
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("1. First request for a new user is always allowed")
    void initialRequestIsAllowed() {
        boolean allowed = isAllowed("user-new");
        assertThat(allowed).isTrue();
        assertThat(strategy.allowRequest("user-new2").retries()).isEqualTo(0);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. Tokens decrease correctly
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("2. Consecutive requests decrease available tokens")
    void tokensDecreaseWithEachRequest() {
        // First CAPACITY requests must all be allowed (bucket starts full)
        for (int i = 0; i < (int) CAPACITY; i++) {
            boolean allowed = isAllowed("user-dec");
            assertThat(allowed)
                    .as("Request %d should be allowed", i + 1)
                    .isTrue();
        }
        // Next request must be blocked
        boolean blocked = isAllowed("user-dec");
        assertThat(blocked)
                .as("Request after capacity exhausted should be blocked")
                .isFalse();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. Refill works after time passes
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("3. Tokens are refilled proportionally after elapsed time")
    void tokensRefillAfterTime() throws Exception {
        // Drain the bucket completely
        for (int i = 0; i < (int) CAPACITY; i++) {
            strategy.allowRequest("user-refill");
        }
        assertThat(isAllowed("user-refill")).isFalse();

        // Manually wind the lastRefillTimestamp back by 60 seconds
        // so the strategy thinks 1 full refill window has elapsed.
        // At 5 tokens/min, 60 s = exactly 5 tokens should be added.
        rewindLastRefillBy("user-refill", 60_000L);

        // After a full refill window the bucket should be full again → allow
        boolean refilled = isAllowed("user-refill");
        assertThat(refilled)
                .as("After 60 s elapsed, tokens should be refilled and request allowed")
                .isTrue();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. Requests blocked when tokens exhausted
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("4. All requests blocked after bucket is exhausted")
    void requestsBlockedWhenTokensExhausted() {
        // Drain
        for (int i = 0; i < (int) CAPACITY; i++) {
            strategy.allowRequest("user-block");
        }

        // All subsequent requests must be blocked
        for (int i = 0; i < 20; i++) {
            boolean allowed = isAllowed("user-block");
            assertThat(allowed)
                    .as("Excess request %d should be blocked", i + 1)
                    .isFalse();
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. Edge case: exact token boundary
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("5. Exactly at token boundary: last token allowed, next blocked")
    void exactTokenBoundary() {
        // Allow CAPACITY - 1 requests (leaving exactly 1 token)
        for (int i = 0; i < (int) CAPACITY - 1; i++) {
            strategy.allowRequest("user-boundary");
        }

        // The (CAPACITY)th request should be allowed (last token consumed)
        boolean last = isAllowed("user-boundary");
        assertThat(last)
                .as("Request at exact capacity boundary should be allowed")
                .isTrue();

        // The very next request must be blocked (0 tokens left)
        boolean over = isAllowed("user-boundary");
        assertThat(over)
                .as("Request just past capacity boundary should be blocked")
                .isFalse();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helper: reflectively rewind lastRefillTimestamp in BucketState
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Rewinds the {@code lastRefillTimestamp} of the given user's bucket by
     * {@code millis} milliseconds using reflection, simulating the passage of time
     * without making the test sleep.
     */
    @SuppressWarnings("unchecked")
    private void rewindLastRefillBy(String userId, long millis) throws Exception {
        Field bucketsField = LocalTokenBucketStrategy.class.getDeclaredField("buckets");
        bucketsField.setAccessible(true);
        var buckets = (java.util.Map<String, com.ratelimiter.model.BucketState>)
                bucketsField.get(strategy);

        com.ratelimiter.model.BucketState state = buckets.get(userId);
        if (state != null) {
            state.setLastRefillTimestamp(state.getLastRefillTimestamp() - millis);
        }
    }
}
