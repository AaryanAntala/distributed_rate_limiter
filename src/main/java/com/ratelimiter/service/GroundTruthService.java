package com.ratelimiter.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;


@Service
public class GroundTruthService {

    private final Map<String, AtomicLong> requestCounts = new ConcurrentHashMap<>();

    
    public long recordRequest(String userId) {
        return requestCounts.computeIfAbsent(userId, k -> new AtomicLong(0))
                .incrementAndGet();
    }

    
    public long getRequestCount(String userId) {
        AtomicLong count = requestCounts.get(userId);
        return count != null ? count.get() : 0L;
    }

   
    public void reset() {
        requestCounts.clear();
    }
}
