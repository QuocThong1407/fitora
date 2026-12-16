package vn.fitora.core.conversation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only history boundary. All queries are scoped to the authenticated user. */
public interface ConversationHistoryStore {
    record Conversation(UUID id, String title, Instant createdAt, Instant lastMessageAt, String lastMessagePreview) { }
    record ConversationPosition(Instant activity, UUID id) { }
    record HistoryMessage(UUID id, String role, String content, Instant createdAt, long sequence) { }
    List<Conversation> conversations(UUID userId, ConversationPosition before, int limit);
    List<HistoryMessage> messages(UUID userId, UUID conversationId, Long before, int limit);
}
