package com.ratelimiter.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.Collections;
import java.util.List;

/**
 * Distributed Token Bucket implementation of {@link RateLimitStrategy}
 * backed by Redis and a Lua script for atomicity.
 *
 * <p>Loads the script from {@code classpath:scripts/token_bucket.lua} once
 * at startup and executes it via {@link StringRedisTemplate}.
 */
@Slf4j
@Component("luaStrategy")
public class LuaStrategy implements RateLimitStrategy {

    private final StringRedisTemplate redisTemplate;
    private DefaultRedisScript<Long> redisScript;

    // Bucket Configuration (defaults match LocalTokenBucketStrategy)
    @Value("${rate-limiter.capacity:100}")
    private double capacity;

    @Value("${rate-limiter.refill-rate-per-minute:100}")
    private double refillRatePerMinute;

    public LuaStrategy(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Initializes the Redis script bean on startup.
     * Pre-loading avoids parsing the script on every request and allows
     * Redis to cache the script's SHA1 digest for faster execution via EVALSHA.
     */
    @PostConstruct
    public void init() {
        redisScript = new DefaultRedisScript<>();
        redisScript.setScriptSource(new ResourceScriptSource(new ClassPathResource("scripts/token_bucket.lua")));
        redisScript.setResultType(Long.class); // Lua script returns 1 or 0
        log.info("Initialized Lua script for rate limiting from scripts/token_bucket.lua");
    }

    /**
     * {@inheritDoc}
     *
     * <p>Executes the atomic Lua script in Redis to calculate refilled tokens
     * and consume a token if available.
     */
    @Override
    public boolean allowRequest(String userId) {
        // Prepare KEYS[1]
        String key = "rate_limit:user:" + userId;
        List<String> keys = Collections.singletonList(key);

        // Prepare ARGV variables
        double refillRatePerMs = refillRatePerMinute / 60_000.0;
        long now = System.currentTimeMillis();

        // TTL = time to refill a fully empty bucket × 2, in milliseconds.
        // This is long enough that an active user's key never expires during use,
        // but inactive keys are automatically evicted after 2 refill windows.
        long ttlMs = (long) Math.ceil((capacity / refillRatePerMs) * 2);

        // Pass arguments as Strings because StringRedisTemplate is used
        Object[] args = new Object[]{
                String.valueOf(capacity),
                String.valueOf(refillRatePerMs),
                String.valueOf(now),
                "1",               // requested tokens
                String.valueOf(ttlMs) // ARGV[5]: TTL in milliseconds
        };

        try {
            // Execute script: returns 1L if allowed, 0L if rejected
            Long result = redisTemplate.execute(redisScript, keys, args);
            boolean allowed = (result != null && result == 1L);

            log.debug("Lua strategy for user {} -> allowed: {}", userId, allowed);
            return allowed;
        } catch (Exception e) {
            log.error("Error executing rate limit Lua script for user {}", userId, e);
            // Fail closed: deny request if Redis is unreachable or script fails
            return false;
        }
    }
}
