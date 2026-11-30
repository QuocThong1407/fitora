// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/GeminiSmokeRunner.java
package vn.fitora.infrastructure.ai;

import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import vn.fitora.core.EmbeddingClient;
import vn.fitora.core.LlmClient;
import vn.fitora.core.Message;
import vn.fitora.core.MessageRole;

@Component
@ConditionalOnProperty(name = "fitora.llm.smoke", havingValue = "true")
class GeminiSmokeRunner implements ApplicationRunner {
    private final LlmClient llmClient;
    private final EmbeddingClient embeddingClient;

    GeminiSmokeRunner(LlmClient llmClient, EmbeddingClient embeddingClient) {
        this.llmClient = llmClient;
        this.embeddingClient = embeddingClient;
    }

    @Override
    public void run(ApplicationArguments args) {
        String reply = llmClient.chat(List.of(
                new Message(MessageRole.SYSTEM, "Bạn là stylist thời trang, trả lời ngắn gọn bằng tiếng Việt.", null),
                new Message(MessageRole.USER, "Gợi ý 1 outfit đi cà phê cuối tuần.", null)));
        System.out.println("[SMOKE] chat: " + reply);

        float[] vector = embeddingClient.embed("áo thun trắng basic");
        System.out.println("[SMOKE] embedding dims=" + vector.length + ", first=" + vector[0]);
    }
}