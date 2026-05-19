package com.ratelimiter.controller;

import com.ratelimiter.service.GroundTruthService;
import com.ratelimiter.service.MetricsLogger;
import com.ratelimiter.service.RateLimitResult;
import com.ratelimiter.service.RateLimiterService;
import com.ratelimiter.service.StatsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class RateLimiterController {

    private final RateLimiterService rateLimiterService;
    private final GroundTruthService groundTruthService;
    private final MetricsLogger metricsLogger;
    private final StatsService statsService;

    /**
     * GET /api/request?user_id={userId}
     *
     * Returns 200 OK when the request is within the allowed rate,
     * or 429 Too Many Requests when the rate limit is exceeded.
     */
    @GetMapping("/request")
    public ResponseEntity<String> handleRequest(@RequestParam("user_id") String userId) {
        // 1. Controller receives request

        // 2. Call GroundTruthService (to keep an absolute count of attempts)
        groundTruthService.recordRequest(userId);

        // 3. Call RateLimiterService
        RateLimitResult result = rateLimiterService.check(userId);
        boolean allowed = result.allowed();

        // 4. Record outcome in StatsService
        if (allowed) {
            statsService.recordAllowed(userId);
        } else {
            statsService.recordBlocked(userId);
        }

        // 5. Log result using MetricsLogger (strategy resolved internally)
        metricsLogger.logMetrics(userId, allowed, result.retries());

        // 6. Return response
        if (allowed) {
            return ResponseEntity
                    .ok("Request allowed for user: " + userId);
        } else {
            return ResponseEntity
                    .status(HttpStatus.TOO_MANY_REQUESTS)
                    .body("Rate limit exceeded for user: " + userId);
        }
    }
}

