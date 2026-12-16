package vn.fitora.core.run;

import java.util.UUID;

/** A persistence operation failed; a write may have committed despite an error. */
public final class RunPersistenceException extends RuntimeException {
    private final UUID runId;
    private final UUID conversationId;
    public RunPersistenceException(UUID runId, UUID conversationId, Throwable cause) {
        super("Run persistence unavailable; write outcome may be unknown", cause);
        this.runId = runId;
        this.conversationId = conversationId;
    }
    public UUID runId() { return runId; }
    public UUID conversationId() { return conversationId; }
}
