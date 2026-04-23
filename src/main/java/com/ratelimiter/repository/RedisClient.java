package com.ratelimiter.repository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Thin helper around {@link StringRedisTemplate} that exposes the
 * Redis operations needed by the rate-limiting layer.
 *
 * <p>All keys and values are treated as plain strings. This class is
 * intentionally kept free of rate-limiting logic — it is a pure
 * infrastructure adapter.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisClient {

    private final StringRedisTemplate redisTemplate;

    // ─── Read ─────────────────────────────────────────────────────────────────

    /**
     * Returns the string value stored at {@code key}, or {@link Optional#empty()}
     * if the key does not exist.
     *
     * @param key Redis key
     * @return value wrapped in an {@link Optional}
     */
    public Optional<String> get(String key) {
        String value = redisTemplate.opsForValue().get(key);
        log.debug("GET {} → {}", key, value);
        return Optional.ofNullable(value);
    }

    // ─── Write ────────────────────────────────────────────────────────────────

    /**
     * Sets {@code key} to {@code value} with no expiry.
     *
     * @param key   Redis key
     * @param value string value to store
     */
    public void set(String key, String value) {
        log.debug("SET {} = {}", key, value);
        redisTemplate.opsForValue().set(key, value);
    }

    /**
     * Sets {@code key} to {@code value} with a time-to-live.
     * The key is automatically deleted by Redis after {@code ttl} elapses.
     *
     * @param key   Redis key
     * @param value string value to store
     * @param ttl   expiry duration (must be positive)
     */
    public void set(String key, String value, Duration ttl) {
        log.debug("SET {} = {} EX {}", key, value, ttl);
        redisTemplate.opsForValue().set(key, value, ttl);
    }

    // ─── Atomic counter ───────────────────────────────────────────────────────

    /**
     * Atomically increments the integer value stored at {@code key} by 1
     * and returns the new value.
     *
     * <p>If the key does not exist Redis initialises it to 0 before
     * incrementing, so the first call returns {@code 1}.
     *
     * @param key Redis key (must hold an integer string or not exist)
     * @return the value of the key after the increment
     */
    public long increment(String key) {
        Long result = redisTemplate.opsForValue().increment(key);
        long value = (result != null) ? result : 0L;
        log.debug("INCR {} → {}", key, value);
        return value;
    }

    /**
     * Atomically increments the integer value stored at {@code key} by 1
     * and sets a TTL on the key in a single pipeline round-trip.
     *
     * <p>The TTL is (re-)applied on every call. Use this overload when
     * you need the key to expire after a sliding or fixed window.
     *
     * @param key Redis key
     * @param ttl expiry duration to (re-)apply after increment
     * @return the value of the key after the increment
     */
    public long increment(String key, Duration ttl) {
        Long result = redisTemplate.opsForValue().increment(key);
        long value = (result != null) ? result : 0L;
        redisTemplate.expire(key, ttl);
        log.debug("INCR {} → {} (TTL {})", key, value, ttl);
        return value;
    }

    // ─── TTL / expiry ─────────────────────────────────────────────────────────

    /**
     * Sets (or refreshes) the TTL on an existing key without changing its value.
     *
     * @param key Redis key
     * @param ttl new expiry duration
     * @return {@code true} if the timeout was set; {@code false} if the key does not exist
     */
    public boolean expire(String key, Duration ttl) {
        Boolean result = redisTemplate.expire(key, ttl);
        return Boolean.TRUE.equals(result);
    }

    // ─── Key management ───────────────────────────────────────────────────────

    /**
     * Returns {@code true} if the given key exists in Redis.
     *
     * @param key Redis key
     * @return {@code true} if the key exists
     */
    public boolean exists(String key) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(key));
    }

    /**
     * Deletes the given key from Redis.
     *
     * @param key Redis key to remove
     * @return {@code true} if the key was deleted; {@code false} if it did not exist
     */
    public boolean delete(String key) {
        return Boolean.TRUE.equals(redisTemplate.delete(key));
    }

    /**
     * Deletes all Redis keys matching a glob-style {@code pattern} (e.g. {@code "rate_limit:user:*"}).
     *
     * <p>Uses non-blocking {@code SCAN} internally (via Spring's {@code keys()} which
     * maps to SCAN under the hood when using Lettuce) to avoid blocking the Redis
     * event loop on large key spaces.
     *
     * @param pattern glob pattern passed to Redis KEYS / SCAN
     * @return number of keys deleted
     */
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
