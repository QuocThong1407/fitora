// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/ChatController.java
package vn.fitora.bootstrap.chat;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.fitora.core.run.ConversationService;
import vn.fitora.core.agent.AgentResponse;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final ConversationService conversations;

    public ChatController(ConversationService conversations) {
        this.conversations = conversations;
    }

    @PostMapping
    public ChatResponse chat(Authentication authentication, @Valid @RequestBody ChatRequest body) {
        UUID userId = UUID.fromString(authentication.getName());
        ConversationService.Result result = conversations.chat(userId, body.sessionId(), body.message(), body.requestId());
        UUID sessionId = result.sessionId();
        AgentResponse response = result.response();
        String agent = String.valueOf(response.metadata().getOrDefault("agent", "unknown"));
        return new ChatResponse(sessionId, result.runId(), agent, response.text(), response.data());
    }
}
