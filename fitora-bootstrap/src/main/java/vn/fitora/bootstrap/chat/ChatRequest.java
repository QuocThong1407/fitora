// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/ChatRequest.java
package vn.fitora.bootstrap.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ChatRequest(UUID sessionId, @NotBlank @Size(max = 4000) String message, UUID requestId) {
}
