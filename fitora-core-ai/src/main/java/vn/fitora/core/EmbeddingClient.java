// fitora-core-ai/src/main/java/vn/fitora/core/EmbeddingClient.java
package vn.fitora.core;

import java.time.Duration;

public interface EmbeddingClient {
    int DIMENSIONS = 768;

    float[] embed(String text);

    default float[] embedAttempt(String text, Duration timeout) { return embed(text); }

    default float[] embed(String text, RunDeadline deadline) {
        if (deadline == null) return embed(text);
        return new ProviderRetryPolicy().execute(deadline, remaining -> embedAttempt(text, remaining));
    }
}
