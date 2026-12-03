// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/MockAiConfiguration.java
package vn.fitora.infrastructure.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.EmbeddingClient;
import vn.fitora.core.LlmClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "fitora.llm.provider", havingValue = "mock", matchIfMissing = true)
class MockAiConfiguration {
    @Bean
    LlmClient llmClient() {
        return new MockLlmClient();
    }

    @Bean
    EmbeddingClient embeddingClient() {
        return new MockEmbeddingClient();
    }

    @Bean
    ImageEmbedder imageEmbedder() {
        return new MockImageEmbedder();
    }
}