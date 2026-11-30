// fitora-core-ai/src/main/java/vn/fitora/core/LlmClient.java
package vn.fitora.core;

import java.util.List;

public interface LlmClient {
    String chat(List<Message> messages);
}