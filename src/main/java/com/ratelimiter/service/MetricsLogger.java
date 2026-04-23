package com.ratelimiter.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 *
 * <h3>CSV columns (v2)</h3>
 * {@code seq, timestamp_iso, epoch_ms, user_id, status, strategy}
 *
 * <p>
 * Strategy is now resolved internally from {@link StrategySelector}
 * so every log entry automatically reflects the active strategy,
 * and callers do not need to pass it explicitly.
 *
 * <h3>Data-integrity guarantees</h3>
 * <ul>
 * <li>Global monotonic {@code seq} via {@link AtomicLong} — no duplicates.</li>
 * <li>{@code flush()} after every write inside a {@code synchronized}
 * block.</li>
 * <li>APPEND mode — existing records are never overwritten.</li>
 * <li>{@code archiveAndReset()} preserves history across experiment runs.</li>
 * </ul>
 */
@Slf4j
@Service
public class MetricsLogger {

    // ─── Config ───────────────────────────────────────────────────────────────

    @Value("${rate-limiter.metrics.file-path:metrics.csv}")
    private String metricsFilePath;

    /**
     * Injected lazily to break the potential circular dependency:
     * StrategySelector → RateLimitStrategy beans → (no dep on MetricsLogger)
     * MetricsLogger → StrategySelector (lazy, resolved after context is ready)
     */
    private final StrategySelector strategySelector;

    public MetricsLogger(@Lazy StrategySelector strategySelector) {
        this.strategySelector = strategySelector;
    }

    // ─── State ────────────────────────────────────────────────────────────────

    private static final String HEADER = "seq,timestamp_iso,epoch_ms,user_id,status,strategy\n";

    private final AtomicLong sequenceCounter = new AtomicLong(0);
    private BufferedWriter writer;

    // ─── Lifecycle ────────────────────────────────────────────────────────────

    @PostConstruct
    public void init() {
        try {
            Path path = Paths.get(metricsFilePath);
            boolean isNew = !Files.exists(path);

            writer = Files.newBufferedWriter(path,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);

            if (isNew) {
                writer.write(HEADER);
                writer.flush();
            }
            log.info("MetricsLogger ready → {}", path.toAbsolutePath());
        } catch (IOException e) {
            log.error("MetricsLogger: cannot open '{}' — metrics disabled", metricsFilePath, e);
        }
    }

    @PreDestroy
    public void cleanup() {
        if (writer == null)
            return;
        synchronized (this) {
            try {
                writer.flush();
                writer.close();
                log.info("MetricsLogger: closed cleanly (last seq={}).", sequenceCounter.get());
            } catch (IOException e) {
                log.error("MetricsLogger: error on shutdown flush/close", e);
            } finally {
                writer = null;
            }
        }
    }

    // ─── Write ────────────────────────────────────────────────────────────────

    /**
     * Appends one research-grade CSV record.
     *
     * <p>
     * Strategy name is resolved from {@link StrategySelector} automatically —
     * callers pass only {@code userId} and the rate-limit decision.
     *
     * @param userId    the requesting user
     * @param isAllowed {@code true} → ALLOWED, {@code false} → BLOCKED
     */
    public void logMetrics(String userId, boolean isAllowed) {
        if (writer == null)
            return;

        // Resolve strategy from selector — consistent across all log entries
        String strategy = strategySelector.getActiveStrategy().getClass().getSimpleName();

        long seq = sequenceCounter.incrementAndGet(); // atomic, outside lock
        Instant now = Instant.now();
        String status = isAllowed ? "ALLOWED" : "BLOCKED";

        String record = seq + ","
                + now.toString() + ","
                + now.toEpochMilli() + ","
                + userId + ","
                + status + ","
                + strategy + "\n";

        synchronized (this) {
            try {
                writer.write(record);
                writer.flush();
            } catch (IOException e) {
                log.error("MetricsLogger: write failed seq={} user='{}': {}",
                        seq, userId, e.getMessage());
            }
        }
    }

    // ─── Archive ──────────────────────────────────────────────────────────────

    /**
     * Archives current CSV to {@code metrics_<epochMs>.csv} and opens a fresh file.
     * Sequence counter is NOT reset so seq numbers remain globally unique.
     */
    public synchronized void archiveAndReset() {
        try {
            if (writer != null) {
                writer.flush();
                writer.close();
                writer = null;
            }

            Path current = Paths.get(metricsFilePath);
            if (Files.exists(current)) {
                String archive = metricsFilePath.replace(".csv",
                        "_" + System.currentTimeMillis() + ".csv");
                Files.move(current, Paths.get(archive),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                log.info("MetricsLogger: archived → '{}'", archive);
            }

            writer = Files.newBufferedWriter(current,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            writer.write(HEADER);
            writer.flush();
            log.info("MetricsLogger: fresh file opened (seq continues at {}).",
                    sequenceCounter.get());

        } catch (IOException e) {
            log.error("MetricsLogger: archiveAndReset failed", e);
        }
    }

    /** Returns the last sequence number written — useful for test assertions. */
    public long getLastSequence() {
        return sequenceCounter.get();
    }
}
