package com.ratelimiter.service;

/**
 * Result of a rate-limit decision.
 *
 * <p>{@code retries} is the number of retry attempts the strategy needed
 * before producing a final answer. Used as the headline metric for the
 * OPTIMISTIC strategy under contention. LOCAL and LUA always report 0.
 */
public record RateLimitResult(boolean allowed, int retries) {

    public static RateLimitResult allow() {
        return new RateLimitResult(true, 0);
    }

    public static RateLimitResult block() {
        return new RateLimitResult(false, 0);
    }

    public static RateLimitResult of(boolean allowed, int retries) {
        return new RateLimitResult(allowed, retries);
    }
}
