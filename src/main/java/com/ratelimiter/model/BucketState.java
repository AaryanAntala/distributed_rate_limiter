package com.ratelimiter.model;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * Holds the token-bucket state for a single user.
 */
@Data
@AllArgsConstructor
public class BucketState {

    /** Current number of available tokens. */
    private double tokens;

    /** Epoch milliseconds of the last refill calculation. */
    private long lastRefillTimestamp;
}
