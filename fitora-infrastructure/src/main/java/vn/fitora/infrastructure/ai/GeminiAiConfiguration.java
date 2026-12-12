// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/GeminiAiConfiguration.java
package vn.fitora.infrastructure.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.EmbeddingClient;
import vn.fitora.core.LlmClient;
import vn.fitora.core.tool.ToolCallingModel;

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
    LlmClient llmClient(GeminiHttp http,
            @Value("${fitora.llm.gemini.model}") String model) {
        return new GeminiLlmClient(http, model);
    }

    @Bean
    @ConditionalOnProperty(name = "fitora.tools.catalog.enabled", havingValue = "true")
    ToolCallingModel geminiToolCallingModel(GeminiHttp http,
            @Value("${fitora.llm.gemini.model}") String model) {
        return new GeminiToolCallingModel(http, model);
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
