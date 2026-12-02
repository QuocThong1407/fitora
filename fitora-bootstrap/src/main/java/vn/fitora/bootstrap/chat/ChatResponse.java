// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/ChatResponse.java
package vn.fitora.bootstrap.chat;

import java.util.Map;
import java.util.UUID;

public record ChatResponse(UUID sessionId, UUID runId, String agent, String reply, Map<String, Object> data) {
}
