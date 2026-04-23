package com.ratelimiter.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Maintains in-memory, thread-safe per-user counters for allowed and blocked requests.
 *
 * <p>Separate from {@link GroundTruthService} which only tracks total attempts;
 * this service tracks the outcome breakdown needed for the admin stats endpoint.
 */
@Service
public class StatsService {

    private final Map<String, AtomicLong> allowedCounts = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> blockedCounts = new ConcurrentHashMap<>();

    // ─── Record ───────────────────────────────────────────────────────────────

    public void recordAllowed(String userId) {
        allowedCounts.computeIfAbsent(userId, k -> new AtomicLong(0)).incrementAndGet();
    }

    public void recordBlocked(String userId) {
        blockedCounts.computeIfAbsent(userId, k -> new AtomicLong(0)).incrementAndGet();
    }

    // ─── Query ────────────────────────────────────────────────────────────────

    public long getAllowedCount(String userId) {
        AtomicLong c = allowedCounts.get(userId);
        return c != null ? c.get() : 0L;
    }

    public long getBlockedCount(String userId) {
        AtomicLong c = blockedCounts.get(userId);
        return c != null ? c.get() : 0L;
    }

    // ─── Reset ────────────────────────────────────────────────────────────────

    public void reset() {
        allowedCounts.clear();
        blockedCounts.clear();
    }
}
