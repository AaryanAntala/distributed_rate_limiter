package com.ratelimiter.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Service for maintaining the absolute ground truth of requests made by each user.
 *
 * <p>This service contains NO rate-limiting logic. It is purely used as an
 * observability and correctness checking tool to compare the allowed/blocked
 * counts against the algorithms during load testing.
 *
 * <p>Uses {@link ConcurrentHashMap} and {@link AtomicLong} to ensure thread-safe
 * counting in a highly concurrent single-node test environment.
 */
@Service
public class GroundTruthService {

    private final Map<String, AtomicLong> requestCounts = new ConcurrentHashMap<>();

    /**
     * Records a request attempt for the given user.
     *
     * @param userId the user who made a request
     * @return the total number of requests for this user so far
     */
    public long recordRequest(String userId) {
        return requestCounts.computeIfAbsent(userId, k -> new AtomicLong(0))
                .incrementAndGet();
    }

    /**
     * Retrieves the total requests for a given user.
     *
     * @param userId the user identifier
     * @return the total number of requests, or 0 if none recorded
     */
    public long getRequestCount(String userId) {
        AtomicLong count = requestCounts.get(userId);
        return count != null ? count.get() : 0L;
    }

    /**
     * Clears all ground truth data (useful between test runs).
     */
    public void reset() {
        requestCounts.clear();
    }
}
