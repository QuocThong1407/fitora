package vn.fitora.bootstrap.observability;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import org.springframework.stereotype.Component;
import vn.fitora.core.run.RunObserver;

@Component
public final class RunMonitoring implements RunObserver {
    private static final System.Logger LOG = System.getLogger(RunMonitoring.class.getName());
    private final MeterRegistry registry;
    private final AtomicInteger active;
    public RunMonitoring(MeterRegistry registry) {
        this.registry = registry;
        this.active = registry.gauge("fitora.runs.active", new AtomicInteger());
    }
    @Override public void started(UUID run, UUID conversation) {
        active.incrementAndGet();
        registry.counter("fitora.runs.started").increment();
        LOG.log(System.Logger.Level.INFO, "run_started runId={0} conversationId={1}", run, conversation);
    }
    @Override public void finished(UUID run, UUID conversation, String outcome, String agent, String errorCode, long durationNanos) {
        active.decrementAndGet();
        registry.counter("fitora.runs.finished", "outcome", outcome).increment();
        registry.timer("fitora.runs.duration", "outcome", outcome).record(durationNanos, TimeUnit.NANOSECONDS);
        LOG.log(System.Logger.Level.INFO, "run_finished runId={0} conversationId={1} outcome={2} agent={3} errorCode={4} durationMs={5}",
                run, conversation, outcome, agent, errorCode, TimeUnit.NANOSECONDS.toMillis(durationNanos));
    }
    @Override public void busy() { registry.counter("fitora.runs.rejected", "reason", "busy").increment(); }
    @Override public void overloaded() { registry.counter("fitora.runs.rejected", "reason", "overloaded").increment(); }
    @Override public void admissionMetrics(int capacity, IntSupplier occupied, IntSupplier lingering) {
        registry.gauge("fitora.admission.capacity", capacity);
        registry.gauge("fitora.admission.occupied", occupied, IntSupplier::getAsInt);
        registry.gauge("fitora.admission.lingering", lingering, IntSupplier::getAsInt);
    }
    @Override public void streamFirstEvent(UUID run, long latencyNanos) {
        registry.timer("fitora.runs.stream.first_event").record(latencyNanos, TimeUnit.NANOSECONDS);
    }
    @Override public void streamFirstContent(UUID run, long latencyNanos) {
        registry.timer("fitora.runs.stream.first_content").record(latencyNanos, TimeUnit.NANOSECONDS);
    }
    @Override public void streamDisconnected(UUID run) {
        registry.counter("fitora.runs.stream.disconnected").increment();
        LOG.log(System.Logger.Level.INFO, "run_stream_disconnected runId={0}", run);
    }
}
