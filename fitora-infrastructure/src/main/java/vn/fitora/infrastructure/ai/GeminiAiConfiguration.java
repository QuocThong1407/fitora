// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/GeminiAiConfiguration.java
package vn.fitora.infrastructure.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.EmbeddingClient;
import vn.fitora.core.LlmClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "fitora.llm.provider", havingValue = "gemini")
class GeminiAiConfiguration {
    @Bean
    LlmClient llmClient(
            @Value("${fitora.llm.gemini.api-key:}") String apiKey,
            @Value("${fitora.llm.gemini.base-url}") String baseUrl,
            @Value("${fitora.llm.gemini.model}") String model) {
        return new GeminiLlmClient(GeminiHttp.create(baseUrl, apiKey), model);
    }

    @Bean
    EmbeddingClient embeddingClient(
            @Value("${fitora.llm.gemini.api-key:}") String apiKey,
            @Value("${fitora.llm.gemini.base-url}") String baseUrl,
            @Value("${fitora.llm.gemini.embedding-model}") String embeddingModel) {
        return new GeminiEmbeddingClient(GeminiHttp.create(baseUrl, apiKey), embeddingModel);
    }

    @Bean
    ImageEmbedder imageEmbedder(
            @Value("${fitora.llm.gemini.api-key:}") String apiKey,
            @Value("${fitora.llm.gemini.base-url}") String baseUrl,
            @Value("${fitora.llm.gemini.multimodal-model:gemini-embedding-2}") String model) {
        return new GeminiImageEmbeddingClient(GeminiHttp.create(baseUrl, apiKey), model);
    }
}