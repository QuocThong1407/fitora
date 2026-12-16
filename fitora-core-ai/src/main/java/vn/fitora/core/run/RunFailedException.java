package vn.fitora.core.run;

import java.util.UUID;

public final class RunFailedException extends RuntimeException {
    private final UUID runId;
    private final UUID conversationId;
    public RunFailedException(UUID runId, UUID conversationId) {
        this(runId, conversationId, null);
    }
    public RunFailedException(UUID runId, UUID conversationId, Throwable cause) {
        super("Run failed", cause);
        this.runId = runId;
        this.conversationId = conversationId;
    }
    public UUID runId() { return runId; }
    public UUID conversationId() { return conversationId; }
}
