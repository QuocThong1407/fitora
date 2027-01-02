// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/gemini/GeminiAiConfiguration.java
package vn.fitora.infrastructure.ai.gemini;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.core.provider.LlmUsageObserver;
import vn.fitora.core.tool.ToolCallingModel;
import vn.fitora.infrastructure.ai.ImageEmbedder;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "fitora.llm.provider", havingValue = "gemini")
class GeminiAiConfiguration {
    @Bean
    GeminiHttp geminiHttp(
            @Value("${fitora.llm.gemini.api-key:}") String apiKey,
            @Value("${fitora.llm.gemini.base-url}") String baseUrl) {
        return GeminiHttp.create(baseUrl, apiKey);
    }

    @Bean
    CircuitBreaker geminiCircuitBreaker(GeminiHttp http) {
        return http.circuitBreaker();
    }

    @Bean
    LlmClient llmClient(GeminiHttp http,
            @Value("${fitora.llm.gemini.model}") String model,
            ObjectProvider<LlmUsageObserver> usageObserver) {
        return new GeminiLlmClient(http, model, usageObserver.getIfAvailable(() -> LlmUsageObserver.NOOP));
    }

    @Bean
    @ConditionalOnProperty(name = "fitora.tools.catalog.enabled", havingValue = "true")
    ToolCallingModel geminiToolCallingModel(GeminiHttp http,
            @Value("${fitora.llm.gemini.model}") String model,
            ObjectProvider<LlmUsageObserver> usageObserver) {
        return new GeminiToolCallingModel(http, model, usageObserver.getIfAvailable(() -> LlmUsageObserver.NOOP));
    }

    @Bean
    EmbeddingClient embeddingClient(GeminiHttp http,
            @Value("${fitora.llm.gemini.embedding-model}") String embeddingModel) {
        return new GeminiEmbeddingClient(http, embeddingModel);
    }

    @Bean
    ImageEmbedder imageEmbedder(GeminiHttp http,
            @Value("${fitora.llm.gemini.multimodal-model:gemini-embedding-2}") String model) {
        return new GeminiImageEmbeddingClient(http, model);
    }
}
