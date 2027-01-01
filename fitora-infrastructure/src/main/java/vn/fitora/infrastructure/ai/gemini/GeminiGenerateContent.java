package vn.fitora.infrastructure.ai.gemini;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.provider.LlmUsage;
import vn.fitora.core.provider.LlmUsageObserver;

final class GeminiGenerateContent {
    private static final System.Logger LOG = System.getLogger(GeminiGenerateContent.class.getName());
    static final String PATH = "/models/{model}:generateContent";

    private GeminiGenerateContent() { }

    static ObjectNode request(JsonMapper mapper, List<Message> messages) {
        ObjectNode body = mapper.createObjectNode();
        ArrayNode contents = body.putArray("contents");
        List<String> system = new ArrayList<>();
        for (Message message : messages) {
            if (message.role() == MessageRole.SYSTEM) {
                system.add(message.content());
                continue;
            }
            ObjectNode item = contents.addObject();
            item.put("role", message.role() == MessageRole.ASSISTANT ? "model" : "user");
            item.putArray("parts").addObject().put("text", message.content());
        }
        if (!system.isEmpty()) {
            body.putObject("systemInstruction")
                    .putArray("parts").addObject()
                    .put("text", String.join("\n\n", system));
        }
        return body;
    }

    static void reportUsage(JsonNode root, String model, String operation, LlmUsageObserver observer) {
        if (observer == null || root == null) {
            return;
        }
        JsonNode usage = root.path("usageMetadata");
        if (!usage.isObject()) {
            return;
        }
        long promptTokens = usage.path("promptTokenCount").asLong(0L);
        long toolUsePromptTokens = usage.path("toolUsePromptTokenCount").asLong(0L);
        long inputTokens = Math.max(0L, promptTokens) + Math.max(0L, toolUsePromptTokens);
        long outputTokens = Math.max(0L, usage.path("candidatesTokenCount").asLong(0L));
        long thoughtTokens = Math.max(0L, usage.path("thoughtsTokenCount").asLong(0L));
        long cachedInputTokens = Math.max(0L, usage.path("cachedContentTokenCount").asLong(0L));
        long totalTokens = Math.max(0L, usage.path("totalTokenCount").asLong(0L));
        if (inputTokens <= 0L && outputTokens <= 0L && thoughtTokens <= 0L
                && cachedInputTokens <= 0L && totalTokens <= 0L) {
            return;
        }
        try {
            observer.record(new LlmUsage(
                    "gemini", model, operation,
                    inputTokens, outputTokens, thoughtTokens, cachedInputTokens, totalTokens));
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "LLM usage observation failed ({0}).",
                    e.getClass().getSimpleName());
        }
    }
}
