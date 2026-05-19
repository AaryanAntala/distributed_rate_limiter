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
    public RateLimitResult check(String userId) {
        RateLimitStrategy strategy = strategySelector.getActiveStrategy();
        RateLimitResult result = strategy.allowRequest(userId);

        if (log.isDebugEnabled()) {
            log.debug("User {} allowed: {} retries: {} (Strategy: {})",
                    userId, result.allowed(), result.retries(), strategy.getClass().getSimpleName());
        }

        return result;
    }
}
