package com.ratelimiter.repository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;


@Slf4j
@Component
@RequiredArgsConstructor
public class RedisClient {

    private final StringRedisTemplate redisTemplate;

    // ─── Read ─────────────────────────────────────────────────────────────────

    public Optional<String> get(String key) {
        String value = redisTemplate.opsForValue().get(key);
        log.debug("GET {} → {}", key, value);
        return Optional.ofNullable(value);
    }

    // ─── Write ────────────────────────────────────────────────────────────────

    public void set(String key, String value) {
        log.debug("SET {} = {}", key, value);
        redisTemplate.opsForValue().set(key, value);
    }

    public void set(String key, String value, Duration ttl) {
        log.debug("SET {} = {} EX {}", key, value, ttl);
        redisTemplate.opsForValue().set(key, value, ttl);
    }

    // ─── Atomic counter ───────────────────────────────────────────────────────

    public long increment(String key) {
        Long result = redisTemplate.opsForValue().increment(key);
        long value = (result != null) ? result : 0L;
        log.debug("INCR {} → {}", key, value);
        return value;
    }


    public long increment(String key, Duration ttl) {
        Long result = redisTemplate.opsForValue().increment(key);
        long value = (result != null) ? result : 0L;
        redisTemplate.expire(key, ttl);
        log.debug("INCR {} → {} (TTL {})", key, value, ttl);
        return value;
    }

    // ─── TTL / expiry ─────────────────────────────────────────────────────────


    public boolean expire(String key, Duration ttl) {
        Boolean result = redisTemplate.expire(key, ttl);
        return Boolean.TRUE.equals(result);
    }

    // ─── Key management ───────────────────────────────────────────────────────


    public boolean exists(String key) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(key));
    }


    public boolean delete(String key) {
        return Boolean.TRUE.equals(redisTemplate.delete(key));
    }


    public long deleteByPattern(String pattern) {
        java.util.Set<String> keys = redisTemplate.keys(pattern);
        if (keys == null || keys.isEmpty()) {
            log.debug("DEL by pattern '{}' → 0 keys matched", pattern);
            return 0L;
        }
        Long deleted = redisTemplate.delete(keys);
        long count = deleted != null ? deleted : 0L;
        log.info("DEL by pattern '{}' → {} key(s) deleted", pattern, count);
        return count;
    }
}
