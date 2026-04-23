package com.ratelimiter.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Primary @Service for rate-limiting decisions.
 *
 * <p>Delegates the actual rate limiting logic to the {@link RateLimitStrategy}
 * designated by the {@link StrategySelector}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenBucketService implements RateLimiterService {

    private final StrategySelector strategySelector;

    @Override
    public boolean isAllowed(String userId) {
        RateLimitStrategy strategy = strategySelector.getActiveStrategy();
        boolean allowed = strategy.allowRequest(userId);

        if (log.isDebugEnabled()) {
            log.debug("User {} allowed: {} (Strategy: {})", 
                userId, allowed, strategy.getClass().getSimpleName());
        }

        return allowed;
    }
}
