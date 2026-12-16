// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/image/ChatImageController.java
package vn.fitora.bootstrap.chat.image;

import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.run.ConversationService;
import vn.fitora.bootstrap.chat.ChatResponse;

@RestController
@RequestMapping("/api/chat/image")
public class ChatImageController {
    static final String DEFAULT_MESSAGE = "Tìm món giống ảnh này";
    private static final int MAX_MESSAGE = 4000;

    private final ConversationService conversations;
    private final ImageUploadService images;

    public ChatImageController(ConversationService conversations, ImageUploadService images) {
        this.conversations = conversations;
        this.images = images;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ChatResponse chatWithImage(Authentication authentication,
            @RequestPart("image") MultipartFile image,
            @RequestParam(name = "message", required = false) String message,
            @RequestParam(name = "sessionId", required = false) UUID sessionId,
            @RequestParam(name = "requestId", required = false) UUID requestId) {
        UUID userId = UUID.fromString(authentication.getName());
        String text = message == null || message.isBlank() ? DEFAULT_MESSAGE : message;
        if (text.length() > MAX_MESSAGE) {
            throw new InvalidImageException(400, "VALIDATION_ERROR", "message must be at most 4000 characters");
        }
        ImageUploadService.Prepared prepared = images.prepare(image);
        ConversationService.Result result = conversations.chatWithAttachments(
                userId, sessionId, text, requestId, prepared.digest(),
                deadline -> List.of(images.embed(prepared, deadline)));
        AgentResponse response = result.response();
        String agent = String.valueOf(response.metadata().getOrDefault("agent", "unknown"));
        return new ChatResponse(result.sessionId(), result.runId(), agent, response.text(), response.data());
    }
}
