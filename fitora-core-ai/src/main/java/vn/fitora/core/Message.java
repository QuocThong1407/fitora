// fitora-core-ai/src/main/java/vn/fitora/core/Message.java
package vn.fitora.core;

import java.time.Instant;
import java.util.Objects;

public record Message(MessageRole role, String content, Instant timestamp) {
    public Message {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(content, "content");
        timestamp = timestamp == null ? Instant.now() : timestamp;
    }
}