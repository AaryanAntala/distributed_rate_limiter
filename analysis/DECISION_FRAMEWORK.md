# Distributed Rate Limiting: Final Decision Framework

Based on the empirical data gathered from the 27 Azure cluster experiments, here is the executive decision framework for selecting a rate-limiting strategy.

## The Core Trade-off
Rate limiting in a distributed system forces an architectural choice between **Throughput** (how fast you can process requests) and **Accuracy** (preventing users from exceeding their quota).

---

### 1. The LUA Strategy (The Industry Standard)
**Recommendation:** **Use for all production-grade distributed systems (e.g., Public APIs, SaaS platforms).**

*   **How it works:** A single Lua script executes the token bucket math atomically inside Redis.
*   **The Data Backing It:** 
    *   **Perfect Accuracy:** Under heavy contention (3,000 RPS on a single user), Lua allowed exactly the mathematical limit with **0 over-allowance**.
    *   **High Resilience:** Under a degraded network (+50ms fault), throughput remained extremely healthy (~2,000 RPS) because it only requires **1 network round-trip** per request.
*   **Reasoning:** It is the only strategy that guarantees strict quotas across a cluster without sacrificing system throughput.

### 2. The OPTIMISTIC Strategy (The Application-Centric Approach)
**Recommendation:** **Use only for low-traffic internal tools or environments where Lua scripting is strictly prohibited by security policies.**

*   **How it works:** Java executes the math locally and uses Redis `WATCH/MULTI/EXEC` to attempt to save the result, retrying if someone else modified the data first.
*   **The Data Backing It:**
    *   **Contention Collapse:** When multiple servers tried to rate-limit the same user, the average request had to retry **nearly 3 times**. Throughput collapsed to a mere **389 RPS** (down from 2,900+).
    *   **Network Fragility:** Because it requires 4 network round-trips, a 50ms network delay caused latency to compound massively (P99 spiked to **5+ seconds**).
*   **Reasoning:** While it keeps business logic inside the application code (which is easier to unit test), the sheer volume of network chatter and transaction collisions makes it too fragile for high-scale public traffic.

### 3. The LOCAL Strategy (The In-Memory Baseline)
**Recommendation:** **Use only for single-server monolithic applications, or as a "soft" throttle to protect internal databases.**

*   **How it works:** Rate limiting is tracked purely in the JVM memory of the specific server handling the request.
*   **The Data Backing It:**
    *   **Maximum Speed:** Maintained the highest throughput (**2,469 RPS**) and lowest latency (**34ms**) since there is zero network overhead.
    *   **Total Accuracy Failure (Drift):** Because the servers do not communicate, the cluster allowed **298,219 excess requests** during the contention test.
*   **Reasoning:** It provides the best possible performance but offers zero consistency. If you have 5 servers behind a load balancer, a user can easily exploit the system to get 5x their allowed capacity.

---

## Final Conclusion
For any multi-node environment where accuracy matters, **Lua scripting within Redis** is mathematically and operationally the superior architecture. It minimizes network round-trips, eliminates application-side locking contention, and provides a single, atomic source of truth.
