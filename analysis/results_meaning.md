# Azure Rate-Limiter Experiments: Detailed Analysis and Results

This document provides a comprehensive breakdown of the 9 experiments conducted on the Azure cluster, detailing their execution methodology and the mathematical proofs derived from their results.

## How the Experiments Were Executed

The research involved a suite of 9 experiments, each repeated 3 times (for 27 total runs) to ensure statistical validity. A custom shell script (`EXPERIMENT_COMMANDS.md`) orchestrated the cluster.

For each run, the orchestration script performed the following sequence:

1.  **`configure_run`**: SSH'd into both Service VMs, rewrote `/etc/rate-limiter/env.conf` to set the required strategy (`LOCAL`, `OPTIMISTIC`, or `LUA`), and restarted the Spring Boot application.
2.  **`inject_fault` / `clear_fault`**: If the experiment required it, this step added a `tc netem` Linux kernel rule to delay all network packets leaving the VM by 50ms.
3.  **`reset_state`**: Made an HTTP call to the `/admin/reset` endpoint to wipe all Redis keys and reset Java counters to 0.
4.  **`run_locust`**: SSH'd into the Locust Load Generator VM and executed either `steady_v2.py` (250 users spread out) or `adversarial_v2.py` (150 users attacking a single bucket) for exactly 5 minutes.
5.  **`harvest_run`**: Downloaded all the generated CSVs from the 3 VMs down to the local machine for Python analysis.

---

## Phase 1: The Steady-State Baseline (EXP01 - EXP03)

**Setup:** `run_locust steady 250` (Uniform load across 250 different users).
**Goal:** Establish the raw throughput and latency overhead of the 3 strategies when there is no resource contention.

### EXP01: LOCAL Steady
*   **What it did:** Rate limiting in JVM memory only. No Redis communication.
*   **Result:** `2,469.5 RPS` | `P99 Latency: 35.3 ms`
*   **Takeaway:** This is the control baseline. It shows the maximum speed the VMs can process HTTP traffic when network storage isn't slowing them down.

### EXP02: OPTIMISTIC Steady
*   **What it did:** Used Redis with `WATCH/MULTI/EXEC` for every request.
*   **Result:** `427.7 RPS` | `P99 Latency: 8,933.3 ms` | `Retry/req: 0.49`
*   **Takeaway:** This proves that requiring 4 separate sequential network round-trips to Redis absolutely crushes performance. Throughput plummeted to 17% of the baseline, and P99 latency spiked heavily due to the queueing effect.

### EXP03: LUA Steady
*   **What it did:** Used an atomic Lua script in Redis.
*   **Result:** `2,461.8 RPS` | `P99 Latency: 87.3 ms`
*   **Takeaway:** A massive win for Lua. By pushing the logic into Redis via a single `EVAL` round-trip, throughput was almost identical to the in-memory `LOCAL` baseline (2461 vs 2469 RPS), with only a negligible bump in P99 latency.

---

## Phase 2: Adversarial Contention (EXP04 - EXP06)

**Setup:** `run_locust adversarial 150` (150 concurrent workers hammering one `hot_user` bucket trying to drain 3,000 requests/sec).
**Goal:** Prove what happens when a distributed system fights over shared state.

### EXP04: LOCAL Adversarial
*   **What it did:** Forced the JVMs to rate limit a massive spike without talking to each other.
*   **Result:** `2,977.9 RPS` | `Over-allowed: 298,219 requests`
*   **Takeaway:** The mathematical proof of "Drift". Because VM1 and VM2 maintained independent token buckets in memory, the system allowed nearly 300,000 more requests than the configured limit intended.

### EXP05: OPTIMISTIC Adversarial
*   **What it did:** Forced 150 workers to fight for an optimistic lock on the `hot_user` Redis keys.
*   **Result:** `389.6 RPS` | `Block Rate: 96.5%` | `Retry/req: 2.92`
*   **Takeaway:** Total system thrash. The retry rate hit nearly 300% (meaning every request failed its lock attempt almost 3 times before succeeding or giving up). The contention caused throughput to collapse to under 400 RPS.

### EXP06: LUA Adversarial
*   **What it did:** Relied on Redis's single-threaded nature to atomically execute the Lua script for the `hot_user`.
*   **Result:** `2,918.1 RPS` | `Over-allowed: 0` | `Retry/req: 0.0`
*   **Takeaway:** The gold standard. Throughput remained massive (~3,000 RPS), there was exactly 0 contention (0 retries), and the bucket allowed exactly the mathematically correct number of requests (0 over-allowed).

---

## Phase 3: Fault Injection (EXP07 - EXP09)

**Setup:** `run_locust steady 250` while the `tc netem` command artificially added **+50ms** of latency to all network traffic leaving the Service VMs.
**Goal:** Observe how sensitive each strategy is to cloud network degradation.

### EXP07: LOCAL Fault (Control)
*   **What it did:** Injected network latency while using the in-memory strategy.
*   **Result:** `P99 Latency: 100.0 ms`
*   **Takeaway:** This acted as the control group. Because LOCAL doesn't reach out to Redis, the application itself remained stable, proving the fault injection was isolated to network traffic.

### EXP08: OPTIMISTIC Fault
*   **What it did:** Optimistic locking over a degraded network.
*   **Result:** `196.4 RPS` | `P99 Latency: 5,200.0 ms`
*   **Takeaway:** Catastrophic degradation. Because Optimistic requires 4 network round-trips, the 50ms penalty compounded severely, reducing throughput to a mere 196 RPS and causing massive request pileups.

### EXP09: LUA Fault
*   **What it did:** Lua scripting over a degraded network.
*   **Result:** `2,003.2 RPS` | `P99 Latency: 203.3 ms`
*   **Takeaway:** Because Lua only requires 1 network round-trip, the latency penalty scaled linearly. Throughput stayed healthy at 2,000+ RPS, and latency remained manageable.

---

## The Final Verdict

The collected data decisively proves that **LUA** is the only production-ready strategy for a distributed cloud environment. 
1. It perfectly handles high-concurrency attacks without collapsing (unlike `OPTIMISTIC`).
2. It prevents drift across multiple nodes (unlike `LOCAL`).
3. It gracefully survives network latency spikes due to its highly efficient single-round-trip architecture.
