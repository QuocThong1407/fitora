package vn.fitora.core.run;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import vn.fitora.core.conversation.Message;

/** Persistence operations that atomically bind runs to conversation messages. */
public interface RunStore {
    record Run(UUID id, UUID conversationId, String status, String agent, String errorCode,
               Instant startedAt, Instant finishedAt) { }
    record RequestMatch(Run run, String requestHash) { }

    /**
     * Reserves execution across instances until the returned action runs.
     * Stores used only within one instance can rely on the Core reservation.
     */
    default Optional<Runnable> tryReserveExecution(UUID conversation) {
        return Optional.of(() -> { });
    }

    List<Message> begin(UUID user, UUID conversation, UUID run, boolean create, String message, int limit);
    List<Message> begin(UUID user, UUID conversation, UUID run, boolean create, String message, int limit, UUID requestId, String requestHash);
    void complete(UUID user, UUID conversation, UUID run, String agent, String message);
    void fail(UUID user, UUID conversation, UUID run, String agent, String errorCode);
    void timeout(UUID user, UUID conversation, UUID run);
    Optional<Run> find(UUID user, UUID run);
    Optional<RequestMatch> findRequest(UUID user, UUID requestId);
    int interruptRunning();
}
