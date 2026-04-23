package com.ratelimiter.service;

/**
 * Available rate-limiting strategies configurable via properties.
 */
public enum StrategyType {
    /** In-memory token bucket. */
    LOCAL,

    /** Distributed token bucket using Redis WATCH/MULTI/EXEC logic. */
    OPTIMISTIC,

    /** Distributed token bucket using atomic Redis Lua scripts. */
    LUA
}
