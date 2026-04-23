-- token_bucket.lua
-- Atomically limits rate based on a token bucket algorithm.
--
-- KEYS[1] = bucket key (e.g., "rate_limit:user:<userId>")
--
-- ARGV[1] = capacity          (max tokens, double)
-- ARGV[2] = refillRate        (tokens added per millisecond, double)
-- ARGV[3] = now               (current epoch timestamp in milliseconds)
-- ARGV[4] = requested         (tokens to consume, usually 1)
-- ARGV[5] = ttlMs             (key TTL in milliseconds; passed from Java as:
--                               math.ceil(capacity / refillRatePerMs) * 2)

local key       = KEYS[1]
local capacity  = tonumber(ARGV[1])
local refillRate = tonumber(ARGV[2])
local now       = tonumber(ARGV[3])
local requested = tonumber(ARGV[4])
local ttlMs     = tonumber(ARGV[5])

-- Get current bucket state
local bucketInfo = redis.call('HMGET', key, 'tokens', 'lastRefill')
local tokens     = tonumber(bucketInfo[1])
local lastRefill = tonumber(bucketInfo[2])

if tokens == nil then
    -- First request for this user: start at full capacity
    tokens     = capacity
    lastRefill = now
else
    -- Refill tokens proportional to elapsed time
    local elapsedMs   = math.max(0, now - lastRefill)
    local tokensToAdd = elapsedMs * refillRate
    tokens     = math.min(capacity, tokens + tokensToAdd)
    lastRefill = now
end

local allowed = 0

if tokens >= requested then
    tokens  = tokens - requested
    allowed = 1
end

-- Persist updated bucket state
redis.call('HMSET', key, 'tokens', tokens, 'lastRefill', lastRefill)

-- Set TTL so inactive keys are automatically cleaned up.
-- ttlMs = ceil(capacity / refillRatePerMs) * 2 — long enough to fully refill
-- an empty bucket twice over, ensuring no live user loses their state.
redis.call('PEXPIRE', key, ttlMs)

return allowed
