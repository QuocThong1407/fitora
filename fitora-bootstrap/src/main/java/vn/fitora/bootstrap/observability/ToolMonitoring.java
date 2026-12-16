package vn.fitora.bootstrap.observability;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import vn.fitora.core.tool.ToolObserver;

@Component
final class ToolMonitoring implements ToolObserver {
    private static final System.Logger LOG = System.getLogger(ToolMonitoring.class.getName());
    private final MeterRegistry registry;

    ToolMonitoring(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void finished(UUID runId, String tool, String outcome, Duration executionTime) {
        if (executionTime != null) {
            registry.timer("fitora.tools.execution.duration", "tool", tool, "outcome", outcome)
                    .record(executionTime.toNanos(), TimeUnit.NANOSECONDS);
        }
        registry.counter("fitora.tools.attempts", "tool", tool, "outcome", outcome).increment();
        LOG.log(System.Logger.Level.INFO,
                "tool_finished runId={0} tool={1} outcome={2} executed={3} executionMs={4}",
                runId, tool, outcome, executionTime != null, executionTime == null ? null : executionTime.toMillis());
    }
}
