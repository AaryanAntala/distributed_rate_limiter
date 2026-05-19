package com.ratelimiter.service;

import com.ratelimiter.model.BucketState;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local (in-memory) Token Bucket implementation of {@link RateLimitStrategy}.
 *
 * <p>Suitable for single-node deployments or as a correctness baseline
 * before migrating to a distributed (Redis-backed) strategy.
 * Capacity and refill rate are loaded from {@code application.yml} to
 * match the behaviour of {@link LuaStrategy} and {@link OptimisticStrategy}.
 */

@Component("localStrategy")
public class LocalTokenBucketStrategy implements RateLimitStrategy {

    private final double capacity;
    private final double refillRatePerMs;

    private final Map<String, BucketState> buckets = new ConcurrentHashMap<>();

    /**
     * @param capacity            maximum tokens per bucket (application.yml: rate-limiter.capacity)
     * @param refillRatePerMinute tokens added per minute  (application.yml: rate-limiter.refill-rate-per-minute)
     */
    public LocalTokenBucketStrategy(
            @Value("${rate-limiter.capacity:100}") double capacity,
            @Value("${rate-limiter.refill-rate-per-minute:100}") double refillRatePerMinute) {
        this.capacity       = capacity;
        this.refillRatePerMs = refillRatePerMinute / 60_000.0;
    }

    @Override
    public RateLimitResult allowRequest(String userId) {
        BucketState bucket = buckets.computeIfAbsent(
                userId,
                id -> new BucketState(capacity, System.currentTimeMillis())
        );

        synchronized (bucket) {
            refill(bucket);

            if (bucket.getTokens() >= 1.0) {
                bucket.setTokens(bucket.getTokens() - 1.0);
                return RateLimitResult.allow();
            }
            return RateLimitResult.block();
        }
    }

    // ─── helpers ──────────────────────────────────────────────────────────────

    private void refill(BucketState bucket) {
        long now       = System.currentTimeMillis();
        long elapsedMs = now - bucket.getLastRefillTimestamp();

        if (elapsedMs <= 0) return;

        double refilled = Math.min(capacity, bucket.getTokens() + elapsedMs * refillRatePerMs);
        bucket.setTokens(refilled);
        bucket.setLastRefillTimestamp(now);
    }
}
