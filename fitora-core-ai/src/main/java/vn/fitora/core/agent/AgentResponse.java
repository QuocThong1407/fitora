// fitora-core-ai/src/main/java/vn/fitora/core/agent/AgentResponse.java
package vn.fitora.core.agent;

import java.util.Map;
import java.util.Objects;

public record AgentResponse(String text, AgentResponseType type,
        Map<String, Object> data, Map<String, Object> metadata) {
    public AgentResponse {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(type, "type");
        data = data == null ? Map.of() : Map.copyOf(data);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }
}