package vn.fitora.core.run;

import java.util.UUID;

public final class RunTimedOutException extends RuntimeException {
    private final UUID runId;
    private final UUID conversationId;
    public RunTimedOutException(UUID runId, UUID conversationId) {
        super("Run timed out");
        this.runId = runId;
        this.conversationId = conversationId;
    }
    public UUID runId() { return runId; }
    public UUID conversationId() { return conversationId; }
}
