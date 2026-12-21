package vn.fitora.core.run;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Transport-independent lifecycle and validated content events emitted during an admitted run. */
public sealed interface RunEvent permits RunEvent.Started, RunEvent.Progress, RunEvent.Content,
        RunEvent.Completed, RunEvent.Failed, RunEvent.TimedOut {

    UUID runId();

    record Started(UUID runId, UUID sessionId) implements RunEvent {
        public Started {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(sessionId, "sessionId");
        }
    }

    record Progress(UUID runId, String stage, String agent) implements RunEvent {
        public Progress {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(stage, "stage");
            agent = agent == null ? "unknown" : agent;
        }
    }

    record Content(UUID runId, int sequence, String delta) implements RunEvent {
        public Content {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(delta, "delta");
        }
    }

    record Completed(UUID runId, UUID sessionId, String agent, String reply, Map<String, Object> data)
            implements RunEvent {
        public Completed {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(agent, "agent");
            Objects.requireNonNull(reply, "reply");
            data = data == null ? Map.of() : Map.copyOf(data);
        }
    }

    record Failed(UUID runId, UUID sessionId, String code, String message) implements RunEvent {
        public Failed {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    record TimedOut(UUID runId, UUID sessionId, String code, String message) implements RunEvent {
        public TimedOut {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }
}
