package com.ratelimiter.service;

/**
 * Contract for rate-limiting decisions.
 *
 * Implementations will check whether a given client (identified by userId)
 * is permitted to make another request, based on the chosen algorithm
 * (e.g., Token Bucket, Sliding Window) backed by a distributed store (Redis).
 */
public interface RateLimiterService {

    /**
     * Determines whether the request from the given user is within the allowed rate.
     *
     * @param userId unique identifier for the requesting client
     * @return {@code true} if the request is allowed; {@code false} if it should be blocked
     */
    boolean isAllowed(String userId);
}
