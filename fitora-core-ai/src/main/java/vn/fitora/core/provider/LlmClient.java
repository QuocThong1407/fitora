// fitora-core-ai/src/main/java/vn/fitora/core/provider/LlmClient.java
package vn.fitora.core.provider;

import java.util.List;
import java.time.Duration;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.execution.ProviderRetryPolicy;
import vn.fitora.core.execution.RunDeadline;

public interface LlmClient {
    String chat(List<Message> messages);

    default String chatAttempt(List<Message> messages, Duration timeout) { return chat(messages); }

    default String chat(List<Message> messages, RunDeadline deadline) {
        if (deadline == null) return chat(messages);
        return new ProviderRetryPolicy().execute(deadline, remaining -> chatAttempt(messages, remaining));
    }
}
