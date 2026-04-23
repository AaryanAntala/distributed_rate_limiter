package com.ratelimiter.controller;

import com.ratelimiter.repository.RedisClient;
import com.ratelimiter.service.GroundTruthService;
import com.ratelimiter.service.MetricsLogger;
import com.ratelimiter.service.StatsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Admin API for resetting experiment state and querying per-user rate limiting
 * stats.
 *
 * <p>
 * Base path: {@code /admin}
 * <ul>
 * <li>{@code POST /admin/reset} — clears all Redis rate-limit keys, in-memory
 * counters, and archives metrics.csv</li>
 * <li>{@code GET /admin/stats?user_id=...} — returns total/allowed/blocked
 * counts for a user</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final RedisClient redisClient;
    private final GroundTruthService groundTruthService;
    private final StatsService statsService;
    private final MetricsLogger metricsLogger;

    // ─── POST /admin/reset ────────────────────────────────────────────────────

    /**
     * Resets the entire system state between experiment runs:
     * <ol>
     * <li>Deletes all Redis keys for all three strategies.</li>
     * <li>Clears in-memory GroundTruth counters.</li>
     * <li>Clears in-memory Stats counters (allowed/blocked).</li>
     * <li>Archives the current metrics.csv and opens a fresh one.</li>
     * </ol>
     */
    @PostMapping("/reset")
    public ResponseEntity<Map<String, Object>> reset() {
        log.info("Admin reset triggered.");

        // 1. Delete all Redis rate-limit keys for every strategy
        long luaDeleted = redisClient.deleteByPattern("rate_limit:user:*"); // LuaStrategy
        long optimisticDeleted = redisClient.deleteByPattern("ratelimit:opt:tokens:*") // OptimisticStrategy tokens
                + redisClient.deleteByPattern("ratelimit:opt:time:*"); // OptimisticStrategy timestamps

        // 2. Clear in-memory GroundTruth counters
        groundTruthService.reset();

        // 3. Clear allowed / blocked stats
        statsService.reset();

        // 4. Archive and reopen metrics.csv
        metricsLogger.archiveAndReset();

        log.info("Reset complete — {} Lua key(s), {} Optimistic key(s) deleted.", luaDeleted, optimisticDeleted);

        return ResponseEntity.ok(Map.of(
                "status", "RESET_COMPLETE",
                "luaKeysDeleted", luaDeleted,
                "optKeysDeleted", optimisticDeleted));
    }

    // ─── GET /admin/stats ─────────────────────────────────────────────────────

    /**
     * Returns a breakdown of total requests, allowed requests and blocked requests
     * for the given {@code user_id}.
     *
     * @param userId the user to query
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> stats(@RequestParam("user_id") String userId) {
        long total = groundTruthService.getRequestCount(userId);
        long allowed = statsService.getAllowedCount(userId);
        long blocked = statsService.getBlockedCount(userId);

        return ResponseEntity.ok(Map.of(
                "userId", userId,
                "total", total,
                "allowed", allowed,
                "blocked", blocked));
    }
}
