// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/GeminiLlmClient.java
package vn.fitora.infrastructure.ai;

import java.util.ArrayList;
import java.util.List;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.LlmClient;
import vn.fitora.core.Message;
import vn.fitora.core.MessageRole;

public class GeminiLlmClient implements LlmClient {
    private final RestClient restClient;
    private final String model;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public GeminiLlmClient(RestClient restClient, String model) {
        this.restClient = restClient;
        this.model = model;
    }

    @Override
    public String chat(List<Message> messages) {
        return chatAttempt(messages, java.time.Duration.ofSeconds(30));
    }

    @Override
    public String chatAttempt(List<Message> messages, java.time.Duration timeout) {
        ObjectNode body = mapper.createObjectNode();
        ArrayNode contents = body.putArray("contents");
        List<String> system = new ArrayList<>();
        for (Message m : messages) {
            if (m.role() == MessageRole.SYSTEM) {
                system.add(m.content());
                continue;
            }
            ObjectNode item = contents.addObject();
            item.put("role", m.role() == MessageRole.ASSISTANT ? "model" : "user");
            item.putArray("parts").addObject().put("text", m.content());
        }
        if (!system.isEmpty()) {
            body.putObject("systemInstruction")
                    .putArray("parts").addObject()
                    .put("text", String.join("\n\n", system));
        }

        String response = GeminiHttp.post(
                restClient, "/models/{model}:generateContent", model, mapper.writeValueAsString(body), timeout);

        StringBuilder text = new StringBuilder();
        for (JsonNode part : mapper.readTree(response).path("candidates").path(0).path("content").path("parts")) {
            text.append(part.path("text").asString(""));
        }
        if (text.isEmpty()) {
            throw new IllegalStateException("Gemini returned no text");
        }
        return text.toString();
    }
}
