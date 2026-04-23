package com.ratelimiter.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * Distributed version of the Ground Truth Service.
 *
 * <p>Unlike the local GroundTruthService which uses an in-memory ConcurrentHashMap,
 * this service uses Redis. If you run 3 separate Spring Boot instances behind a
 * Load Balancer, all 3 will increment the same keys in Redis, giving you a perfectly
 * accurate global count of all requests attempted.
 */
@Service
@RequiredArgsConstructor
public class DistributedGroundTruthService {

    private final StringRedisTemplate redisTemplate;
    private static final String KEY_PREFIX = "groundtruth:user:";

    /**
     * Records a request attempt by physically incrementing a counter in Redis.
     *
     * @param userId the user who made a request
     * @return the total number of requests for this user globally
     */
    public long recordRequest(String userId) {
        String key = KEY_PREFIX + userId;
        // The Redis 'INCR' command is perfectly atomic.
        // Even if 3 servers hit it simultaneously, the number will increment flawlessly.
        Long count = redisTemplate.opsForValue().increment(key);
        return count != null ? count : 0L;
    }

    /**
     * Retrieves the total requests for a given user from Redis.
     *
     * @param userId the user identifier
     * @return the total number of requests, or 0 if none recorded
     */
    public long getRequestCount(String userId) {
        String key = KEY_PREFIX + userId;
        String countStr = redisTemplate.opsForValue().get(key);
        return countStr != null ? Long.parseLong(countStr) : 0L;
    }

    /**
     * Clears all ground truth data across all servers by deleting the Redis keys.
     */
    public void reset() {
        Set<String> keys = redisTemplate.keys(KEY_PREFIX + "*");
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
    }
}
