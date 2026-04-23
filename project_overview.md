Project Overview
rate-limiter-service — A Spring Boot 3.4.4 + Java 17 + Redis service implementing three different distributed rate-limiting algorithms, with full observability tooling and a REST API. Built as Phase 1 of a research project comparing algorithm performance under load.

File Map
rate-limiter-service/
├── pom.xml
├── src/main/
│   ├── java/com/ratelimiter/
│   │   ├── RateLimiterServiceApplication.java      ← Spring Boot entry point
│   │   ├── config/
│   │   │   └── RedisConfig.java                    ← Redis connection config
│   │   ├── controller/
│   │   │   ├── RateLimiterController.java           ← Primary API endpoint
│   │   │   └── AdminController.java                 ← Admin/reset/stats endpoints
│   │   ├── model/
│   │   │   └── BucketState.java                     ← POJO for in-memory strategy
│   │   ├── repository/
│   │   │   └── RedisClient.java                     ← Redis operations wrapper
│   │   └── service/
│   │       ├── RateLimitStrategy.java               ← Interface for all algorithms
│   │       ├── StrategyType.java                    ← Enum: LOCAL / LUA / OPTIMISTIC
│   │       ├── StrategySelector.java                ← Picks strategy from config
│   │       ├── LocalTokenBucketStrategy.java        ← In-memory token bucket
│   │       ├── LuaStrategy.java                     ← Redis Lua atomic strategy
│   │       ├── OptimisticStrategy.java              ← Redis WATCH/MULTI/EXEC strategy
│   │       ├── TokenBucketService.java              ← Delegates to selected strategy
│   │       ├── RateLimiterService.java              ← Interface: isAllowed(userId)
│   │       ├── GroundTruthService.java              ← Tracks total request attempts
│   │       ├── MetricsLogger.java                   ← CSV logger for research data
│   │       └── StatsService.java                    ← Per-user allowed/blocked counters
│   └── resources/
│       ├── application.yml
│       └── scripts/
│           └── token_bucket.lua                     ← Redis Lua script
└── src/test/java/com/ratelimiter/
    ├── RateLimiterServiceApplicationTests.java      ← Context load test
    ├── RateLimiterIntegrationTest.java              ← Full flow with real Redis (Testcontainers)
    └── service/
        ├── TokenBucketServiceTest.java              ← Unit tests: 5 algorithm test cases
        └── ConcurrencyTest.java                     ← 200-thread load test across all strategies
1. Configuration — 

application.yml
yaml
rate-limiter:
  strategy: LOCAL           # Switch to: LUA, OPTIMISTIC
  capacity: 100             # Max tokens per bucket
  refill-rate-per-minute: 100
  metrics.file-path: metrics.csv
spring.data.redis:
  host: ${REDIS_HOST:localhost}
  port: ${REDIS_PORT:6379}
  lettuce.pool:
    max-active: 16
One YAML property swap switches the entire rate-limiting algorithm at runtime. All three strategies read capacity and refill rate from the same keys, making benchmark comparisons fair.

2. API Layer

RateLimiterController
 — GET /api/request?user_id=...
The primary research endpoint. Every call executes exactly this ordered flow:

1. groundTruthService.recordRequest(userId)   → increment absolute attempt counter
2. rateLimiterService.isAllowed(userId)        → run the rate-limiting algorithm
3. statsService.record(Allowed|Blocked)(userId)→ increment outcome counter
4. metricsLogger.logMetrics(userId, allowed)   → flush row to metrics.csv
5. Return 200 OK or 429 Too Many Requests

AdminController
Endpoint	Action
POST /admin/reset	Deletes all Redis keys (rate_limit:user:*, ratelimit:opt:*), clears in-memory counters (GroundTruth + Stats), archives metrics.csv → metrics_<epochMs>.csv, opens fresh CSV
GET /admin/stats?user_id=...	Returns { total, allowed, blocked } for any user
3. Rate Limiting Algorithms
All three implement RateLimitStrategy.allowRequest(String userId).

A. 

LocalTokenBucketStrategy
 — strategy: LOCAL
Storage: ConcurrentHashMap<String, BucketState> (pure in-memory, JVM-only)
Algorithm: Token Bucket. On each call: compute elapsed ms since last refill, add elapsed × rate_per_ms tokens (capped at capacity), consume 1 token if available.
Thread safety: synchronized(bucket) block per user object
Use case: Single-node baseline. Maximum possible throughput because there's no network I/O.
Config: Reads capacity and refill-rate-per-minute from 

application.yml
 via @Value constructor injection.
B. 

LuaStrategy
 — strategy: LUA
Storage: Redis Hash per user (HMGET/HMSET on rate_limit:user:<userId>)
Algorithm: Same Token Bucket math, but executed atomically inside Redis as a Lua script.
Atomicity: Redis is single-threaded; EVAL executes the entire script without interruption — no race conditions regardless of how many Java instances run concurrently.
TTL: Every call also runs PEXPIRE key, ttlMs where ttlMs = ceil(capacity / refillRatePerMs) × 2. Inactive keys are garbage-collected automatically.
Lua script (

token_bucket.lua
) receives:
ARGV[1] = capacity
ARGV[2] = refillRate per millisecond
ARGV[3] = current timestamp (ms)
ARGV[4] = tokens requested (always 1)
ARGV[5] = TTL in ms
Returns: 1L = allowed, 0L = blocked
Fail policy: If Redis is unreachable, returns false (fail-closed).
C. 

OptimisticStrategy
 — strategy: OPTIMISTIC
Storage: Two Redis String keys per user: ratelimit:opt:tokens:<userId> and ratelimit:opt:time:<userId>
Algorithm: Optimistic locking via Redis transactions.
WATCH both keys
Read current tokens + timestamp in Java
Calculate refill math in Java
MULTI → queue two SET commands → EXEC
If another client modified the keys between WATCH and EXEC, EXEC returns empty → retry up to 3 times
When it degrades: Under very high concurrency, transaction collisions increase, retries spike, and latency grows. This is precisely the research observation you want to benchmark against Lua.
Fail policy: After 3 failed retries or any Redis exception → false (fail-closed).
4. Infrastructure

StrategySelector
Uses Spring's map-injection: all RateLimitStrategy beans are injected as a Map<String, RateLimitStrategy>. On startup, reads rate-limiter.strategy from config, converts it to a bean name (localStrategy, luaStrategy, optimisticStrategy), and returns that instance.


RedisClient
A clean wrapper over StringRedisTemplate providing: 

get
, 

set
, 

set(ttl)
, 

increment
, 

expire
, 

exists
, 

delete
, and 

deleteByPattern(glob)
 (used by admin reset).

RedisConfig
Forces StringRedisTemplate so all Redis keys are human-readable plain strings (not Java-serialized binary).

5. Observability / Research Tools

GroundTruthService
ConcurrentHashMap<String, AtomicLong> tracking every request attempt per user, completely independently of any rate-limiting logic. Gives you the denominator for accuracy calculations.


StatsService
Two ConcurrentHashMap<String, AtomicLong> maps — one for ALLOWED, one for BLOCKED. Used by GET /admin/stats to return instant breakdowns without parsing the CSV.


MetricsLogger
Research-grade CSV writer:

Columns: seq, timestamp_iso, epoch_ms, user_id, status, strategy
seq — global monotonic AtomicLong, incremented outside the write lock. Gaps = write failures, never duplicates.
epoch_ms — second timestamp column for pandas/matplotlib graphing
Strategy — resolved from 

StrategySelector
 internally. Injected @Lazy to break circular dependency.
flush() after every record — zero data loss on crash.

archiveAndReset()
 — used by POST /admin/reset to preserve past experiment data while resetting counters.
6. Tests
Unit Tests — 

TokenBucketServiceTest.java
 (5 cases)
Test	Technique
First request allowed	Fresh strategy instance
Tokens decrease correctly	Loop to capacity
Refill after time passes	Reflection to rewind timestamp — no Thread.sleep()
Requests blocked when exhausted	20 extra calls post-drain
Exact token boundary	Drain to capacity-1, check last-allowed then first-blocked
Concurrency Test — 

ConcurrencyTest.java
200 threads launch simultaneously behind a CountDownLatch "starting gun"
Parameterized over all three strategies
Asserts allowed ≤ 100 (capacity) — any over-count is a proven race condition
Redis-backed strategies use a mock that delegates to a shared in-memory bucket
Integration Test — 

RateLimiterIntegrationTest.java
 (6 cases)
Uses Testcontainers (redis:7-alpine) — a real Redis process started per test class. Tests:

First request → 200 OK
Capacity enforced → 429 after 5 requests
Redis hash key physically created
Two users have independent buckets
Admin reset restores full capacity
Admin stats counters are correct
7. How to Run
bash
# Run app (requires Redis on localhost:6379)
mvn spring-boot:run
# Unit tests only (no Redis/Docker needed)
mvn test -Dtest="TokenBucketServiceTest,ConcurrencyTest"
# Full test suite including integration (Docker must be running)
mvn test
