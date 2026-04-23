package com.ratelimiter.service;

/**
 * Strategy contract for rate-limiting decisions.
 *
 * <p>Implementations may use different algorithms (Token Bucket,
 * Sliding Window, Fixed Window, etc.) backed by either local memory
 * or a distributed store such as Redis.
 */
public interface RateLimitStrategy {

    /**
     * Determines whether the next request from {@code userId} is permitted.
     *
     * @param userId unique identifier for the requesting client
     * @return {@code true} if the request should be allowed; {@code false} if it should be blocked
     */
    boolean allowRequest(String userId);
}
