// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/gemini/GeminiLlmClient.java
package vn.fitora.infrastructure.ai.gemini;

import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.core.provider.LlmUsageObserver;
import vn.fitora.core.conversation.Message;

public class GeminiLlmClient implements LlmClient {
    private final GeminiHttp http;
    private final String model;
    private final LlmUsageObserver usageObserver;
    private final JsonMapper mapper = JsonMapper.builder().build();

    GeminiLlmClient(GeminiHttp http, String model) {
        this(http, model, LlmUsageObserver.NOOP);
    }

    GeminiLlmClient(GeminiHttp http, String model, LlmUsageObserver usageObserver) {
        this.http = http;
        this.model = model;
        this.usageObserver = usageObserver == null ? LlmUsageObserver.NOOP : usageObserver;
    }

    @Override
    public String chat(List<Message> messages) {
        return chatAttempt(messages, java.time.Duration.ofSeconds(30));
    }

    @Override
    public String chatAttempt(List<Message> messages, java.time.Duration timeout) {
        ObjectNode body = GeminiGenerateContent.request(mapper, messages);
        String response = http.post(GeminiGenerateContent.PATH, model, mapper.writeValueAsString(body), timeout);

        JsonNode root = mapper.readTree(response);
        GeminiGenerateContent.reportUsage(root, model, "chat", usageObserver);
        StringBuilder text = new StringBuilder();
        for (JsonNode part : root.path("candidates").path(0).path("content").path("parts")) {
            text.append(part.path("text").asString(""));
        }
        if (text.isEmpty()) {
            throw new IllegalStateException("Gemini returned no text");
        }
        return text.toString();
    }
}
