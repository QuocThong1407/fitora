// fitora-core-ai/src/main/java/vn/fitora/core/LlmClient.java
package vn.fitora.core;

import java.util.List;
import java.time.Duration;

public interface LlmClient {
    String chat(List<Message> messages);

    default String chatAttempt(List<Message> messages, Duration timeout) { return chat(messages); }

    default String chat(List<Message> messages, RunDeadline deadline) {
        if (deadline == null) return chat(messages);
        return new ProviderRetryPolicy().execute(deadline, remaining -> chatAttempt(messages, remaining));
    }
}
