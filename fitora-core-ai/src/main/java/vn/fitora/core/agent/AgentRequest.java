// fitora-core-ai/src/main/java/vn/fitora/core/agent/AgentRequest.java
package vn.fitora.core.agent;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import vn.fitora.core.conversation.ConversationContext;
import vn.fitora.core.execution.RunDeadline;

/** attachments: image vectors for Visual Search, may be empty. */
public record AgentRequest(UUID userId, UUID sessionId, String message,
        ConversationContext context, List<float[]> attachments, RunDeadline deadline, UUID runId) {
    public AgentRequest(UUID userId, UUID sessionId, String message, ConversationContext context, List<float[]> attachments) {
        this(userId, sessionId, message, context, attachments, null);
    }
    public AgentRequest(UUID userId, UUID sessionId, String message, ConversationContext context,
            List<float[]> attachments, RunDeadline deadline) {
        this(userId, sessionId, message, context, attachments, deadline, null);
    }
    public AgentRequest {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(message, "message");
        context = context == null ? new ConversationContext(sessionId, userId, List.of()) : context;
        attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }
}
