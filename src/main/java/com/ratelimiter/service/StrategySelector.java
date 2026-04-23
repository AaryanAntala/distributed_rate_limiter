package com.ratelimiter.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Selects the active {@link RateLimitStrategy} based on the application
 * configuration.
 */
@Component
public class StrategySelector {

    private final RateLimitStrategy activeStrategy;

    /**
     * Constructs the selector and wires the appropriate strategy.
     *
     * <p>
     * Spring injects all beans implementing {@link RateLimitStrategy} into the
     * {@code strategies} map,
     * keyed by their bean name (e.g., "localStrategy", "luaStrategy",
     * "optimisticStrategy").
     *
     * @param strategies   map of all available strategy beans
     * @param strategyType the configured strategy type from application.yml
     */
    public StrategySelector(
            Map<String, RateLimitStrategy> strategies,
            @Value("${rate-limiter.strategy:LOCAL}") StrategyType strategyType) {

        this.activeStrategy = switch (strategyType) {

            case LOCAL -> strategies.get("localStrategy");
            case OPTIMISTIC -> strategies.get("optimisticStrategy");
            case LUA -> strategies.get("luaStrategy");
        };

        if (this.activeStrategy == null) {
            throw new IllegalStateException("Failed to find bean for strategy type: " + strategyType);
        }
    }

    /**
     * Returns the active strategy based on application configuration.
     */
    public RateLimitStrategy getActiveStrategy() {
        return activeStrategy;
    }
}
