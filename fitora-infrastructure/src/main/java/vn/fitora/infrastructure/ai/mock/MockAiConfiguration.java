// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/mock/MockAiConfiguration.java
package vn.fitora.infrastructure.ai.mock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.infrastructure.ai.ImageEmbedder;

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