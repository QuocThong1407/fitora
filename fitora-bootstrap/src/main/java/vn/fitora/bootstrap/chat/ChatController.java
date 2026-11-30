// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/ChatController.java
package vn.fitora.bootstrap.chat;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.fitora.core.AgentOrchestrator;
import vn.fitora.core.AgentRequest;
import vn.fitora.core.AgentResponse;
import vn.fitora.core.ConversationContext;
import vn.fitora.core.Message;
import vn.fitora.core.MessageRole;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final AgentOrchestrator orchestrator;

    public ChatController(AgentOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping
    public ChatResponse chat(Authentication authentication, @Valid @RequestBody ChatRequest body) {
        UUID userId = UUID.fromString(authentication.getName());
        UUID sessionId = body.sessionId() != null ? body.sessionId() : UUID.randomUUID();
        ConversationContext context = new ConversationContext(sessionId, userId,
                List.of(new Message(MessageRole.USER, body.message(), null)));
        AgentResponse response = orchestrator.handle(
                new AgentRequest(userId, sessionId, body.message(), context, List.of()));
        String agent = String.valueOf(response.metadata().getOrDefault("agent", "unknown"));
        return new ChatResponse(sessionId, agent, response.text(), response.data());
    }
}