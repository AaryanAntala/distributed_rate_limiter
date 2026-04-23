package com.ratelimiter.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Distributed Token Bucket implementation of {@link RateLimitStrategy}
 * backed by Redis using optimistic locking (WATCH/MULTI/EXEC).
 *
 * <p>Retries up to {@value #MAX_RETRIES} times if another client
 * modifies the bucket state while a transaction is pending.
 */
@Slf4j
@Component("optimisticStrategy")
public class OptimisticStrategy implements RateLimitStrategy {

    private static final int MAX_RETRIES = 3;

    private final StringRedisTemplate redisTemplate;

    @Value("${rate-limiter.capacity:100}")
    private double capacity;

    @Value("${rate-limiter.refill-rate-per-minute:100}")
    private double refillRatePerMinute;

    public OptimisticStrategy(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public boolean allowRequest(String userId) {
        String tokensKey = "ratelimit:opt:tokens:" + userId;
        String timeKey = "ratelimit:opt:time:" + userId;
        double refillRatePerMs = refillRatePerMinute / 60_000.0;

        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            long now = System.currentTimeMillis();

            try {
                // SessionCallback ensures all operations in this block happen on the same Redis connection
                List<Object> txResults = redisTemplate.execute(new SessionCallback<List<Object>>() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public List<Object> execute(RedisOperations operations) throws DataAccessException {
                        RedisOperations<String, String> ops = operations;

                        // 1. WATCH keys for concurrent modifications
                        ops.watch(List.of(tokensKey, timeKey));

                        // 2. Read current state
                        String tokensStr = ops.opsForValue().get(tokensKey);
                        String timeStr = ops.opsForValue().get(timeKey);

                        double tokens;
                        long lastRefill;

                        if (tokensStr == null || timeStr == null) {
                            tokens = capacity;
                            lastRefill = now;
                        } else {
                            tokens = Double.parseDouble(tokensStr);
                            lastRefill = Long.parseLong(timeStr);
                            
                            // 3. Calculate refill
                            long elapsedMs = Math.max(0, now - lastRefill);
                            double tokensToAdd = elapsedMs * refillRatePerMs;
                            tokens = Math.min(capacity, tokens + tokensToAdd);
                            lastRefill = now;
                        }

                        // 4. Check if allowed
                        if (tokens < 1.0) {
                            // Fast-fail: unwatch and return empty to indicate blocked (no transaction needed)
                            ops.unwatch();
                            return List.of(Boolean.FALSE);
                        }

                        // Consume 1 token
                        tokens -= 1.0;

                        // 5. Begin MULTI and queue SET commands
                        ops.multi();
                        ops.opsForValue().set(tokensKey, String.valueOf(tokens));
                        ops.opsForValue().set(timeKey, String.valueOf(lastRefill));

                        // 6. EXEC (returns empty list if WATCH failed)
                        return ops.exec();
                    }
                });

                // If txResults is null or empty, the EXEC failed due to a concurrent modification (WATCH triggered)
                if (txResults == null || txResults.isEmpty()) {
                    log.debug("Optimistic lock attempt {} failed for user {}", attempt, userId);
                    continue; // Retry loop
                }

                // If we fast-failed because tokens < 1, our List contains [FALSE]
                if (txResults.size() == 1 && txResults.get(0).equals(Boolean.FALSE)) {
                    return false;
                }

                // EXEC succeeded
                return true;

            } catch (Exception e) {
                log.error("Error executing optimistic rate limit for user {}", userId, e);
                return false; // Fail closed on exceptions connecting to Redis
            }
        }

        log.warn("Exceeded max retries ({}) for optimistic rate limiting user {}", MAX_RETRIES, userId);
        return false; // Fail closed if we keep getting concurrent modification collisions
    }
}
