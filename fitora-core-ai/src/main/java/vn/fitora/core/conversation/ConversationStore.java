package vn.fitora.core.conversation;

import java.util.List;
import java.util.UUID;

/** Persistence boundary for authorized conversation operations. */
public interface ConversationStore {
    void verifyAccess(UUID userId, UUID sessionId);
    List<Message> begin(UUID userId, UUID sessionId, boolean create, String message, int limit);
    void appendAssistant(UUID userId, UUID sessionId, String message);
}
