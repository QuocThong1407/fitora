// fitora-core-ai/src/main/java/vn/fitora/core/conversation/ConversationContext.java
package vn.fitora.core.conversation;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record ConversationContext(UUID sessionId, UUID userId, List<Message> messages) {
    public ConversationContext {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(userId, "userId");
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}