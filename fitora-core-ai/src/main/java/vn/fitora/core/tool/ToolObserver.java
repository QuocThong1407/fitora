package vn.fitora.core.tool;

import java.time.Duration;
import java.util.UUID;

@FunctionalInterface
public interface ToolObserver {
    /** Tool is a registry name or a fixed fallback. Duration is null if execution never started. */
    void finished(UUID runId, String tool, String outcome, Duration executionTime);
}
