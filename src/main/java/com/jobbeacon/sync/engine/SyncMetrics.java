package com.jobbeacon.sync.engine;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Metrics of the CDC → Elasticsearch pipeline (Prometheus: {@code sync_*}), drawn on the Grafana "Sync" dashboard.
 *
 * <p>Sync lag = {@code time() - sync_cdc_last_source_timestamp_seconds}: the commit time in Postgres of the last
 * change written to Elasticsearch. Debezium writes a heartbeat row every 10 s, so on a healthy, idle pipeline the lag
 * stays around 10-20 s; it only keeps growing when the pipeline is stuck or down.
 */
@Component
public class SyncMetrics {

    private final AtomicLong running = new AtomicLong();
    private final AtomicLong lastSourceMillis = new AtomicLong();
    private final AtomicLong lastBatchMillis = new AtomicLong();
    private final Counter restarts;
    private final Counter batchesSucceeded;
    private final Counter batchesFailed;
    private final Counter events;
    private final Counter indexed;
    private final Counter deleted;
    private final Timer bulk;

    public SyncMetrics(MeterRegistry registry) {
        Gauge.builder("sync.cdc.running", running, AtomicLong::get)
            .description("1 while the CDC engine is streaming, 0 while it is stopped or waiting to retry")
            .register(registry);
        Gauge.builder("sync.cdc.last.source.timestamp", lastSourceMillis, value -> value.get() / 1000.0)
            .description("Postgres commit time (epoch seconds) of the last change written to Elasticsearch")
            .baseUnit("seconds")
            .register(registry);
        Gauge.builder("sync.cdc.last.batch.timestamp", lastBatchMillis, value -> value.get() / 1000.0)
            .description("Time (epoch seconds) the last batch was written to Elasticsearch")
            .baseUnit("seconds")
            .register(registry);
        restarts = Counter.builder("sync.cdc.restarts")
            .description("Times the CDC engine stopped with an error and was restarted")
            .register(registry);
        batchesSucceeded = Counter.builder("sync.cdc.batches").tag("outcome", "success").register(registry);
        batchesFailed = Counter.builder("sync.cdc.batches").tag("outcome", "failure").register(registry);
        events = Counter.builder("sync.cdc.events")
            .description("Change events received from Debezium, heartbeats included")
            .register(registry);
        indexed = Counter.builder("sync.index.operations").tag("action", "index").register(registry);
        deleted = Counter.builder("sync.index.operations").tag("action", "delete").register(registry);
        bulk = Timer.builder("sync.index.bulk")
            .description("Duration of one Elasticsearch bulk request")
            .publishPercentileHistogram()
            .register(registry);
    }

    public void streaming(boolean value) {
        running.set(value ? 1 : 0);
    }

    public void restarted() {
        restarts.increment();
    }

    public void events(int count) {
        events.increment(count);
    }

    /** A batch reached Elasticsearch; {@code sourceMillis} is the newest source commit time in it (0 if unknown). */
    public void batchSucceeded(long sourceMillis) {
        batchesSucceeded.increment();
        lastBatchMillis.set(System.currentTimeMillis());
        if (sourceMillis > 0) {
            lastSourceMillis.accumulateAndGet(sourceMillis, Math::max);
        }
    }

    public void batchFailed() {
        batchesFailed.increment();
    }

    public void operations(long indexCount, long deleteCount) {
        indexed.increment(indexCount);
        deleted.increment(deleteCount);
    }

    public Timer bulkTimer() {
        return bulk;
    }
}
