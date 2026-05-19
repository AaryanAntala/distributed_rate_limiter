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


@Slf4j
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final RedisClient redisClient;
    private final GroundTruthService groundTruthService;
    private final StatsService statsService;
    private final MetricsLogger metricsLogger;

    @PostMapping("/reset")
    public ResponseEntity<Map<String, Object>> reset() {
        log.info("Admin reset triggered.");

        // 1. Delete all Redis rate-limit keys for every strategy
        long luaDeleted = redisClient.deleteByPattern("rate_limit:user:*"); // LuaStrategy
        long optimisticDeleted = redisClient.deleteByPattern("ratelimit:opt:tokens:*") // OptimisticStrategy tokens
                + redisClient.deleteByPattern("ratelimit:opt:time:*"); // OptimisticStrategy timestamps
        long groundTruthDeleted = redisClient.deleteByPattern("groundtruth:user:*"); // DistributedGroundTruthService

        // 2. Clear in-memory GroundTruth counters
        groundTruthService.reset();

        // 3. Clear allowed / blocked stats
        statsService.reset();

        // 4. Archive and reopen metrics.csv
        metricsLogger.archiveAndReset();

        log.info("Reset complete — {} Lua key(s), {} Optimistic key(s), {} GroundTruth key(s) deleted.",
                luaDeleted, optimisticDeleted, groundTruthDeleted);

        return ResponseEntity.ok(Map.of(
                "status", "RESET_COMPLETE",
                "luaKeysDeleted", luaDeleted,
                "optKeysDeleted", optimisticDeleted,
                "groundTruthKeysDeleted", groundTruthDeleted));
    }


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
