package vn.fitora.infrastructure.ai.gemini;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.tool.Tool;
import vn.fitora.core.tool.ToolCall;
import vn.fitora.core.tool.ToolCallingModel;

/** Maps Gemini's native proposals to Core. Core alone authorizes and executes tools. */
final class GeminiToolCallingModel implements ToolCallingModel {
    private static final TypeReference<Map<String, Object>> ARGUMENTS = new TypeReference<>() { };
    private final JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private final GeminiHttp http;
    private final String model;

    GeminiToolCallingModel(GeminiHttp http, String model) {
        this.http = http;
        this.model = model;
    }

    @Override
    public Optional<ToolCall> chooseTool(List<Message> messages, List<Tool.Definition> allowedTools, Duration timeout) {
        ObjectNode request = GeminiGenerateContent.request(mapper, messages);
        ArrayNode declarations = request.putArray("tools").addObject().putArray("functionDeclarations");
        for (Tool.Definition definition : allowedTools) {
            ObjectNode declaration = declarations.addObject()
                    .put("name", definition.name())
                    .put("description", definition.description());
            declaration.set("parametersJsonSchema", mapper.valueToTree(definition.inputSchema()));
        }
        request.putObject("toolConfig").putObject("functionCallingConfig").put("mode", "AUTO");
        request.putObject("generationConfig").put("candidateCount", 1);
        String response = http.post(GeminiGenerateContent.PATH, model, mapper.writeValueAsString(request), timeout);
        return parseProposal(response);
    }

    private Optional<ToolCall> parseProposal(String response) {
        if (response == null || response.isBlank()) throw invalidResponse();
        try {
            JsonNode candidates = mapper.readTree(response).path("candidates");
            if (!candidates.isArray() || candidates.size() != 1) throw invalidResponse();

            JsonNode candidate = candidates.path(0);
            JsonNode parts = candidate.path("content").path("parts");
            if (!"STOP".equals(candidate.path("finishReason").asString("")) || !parts.isArray()) {
                throw invalidResponse();
            }

            ToolCall call = null;
            boolean hasVisibleText = false;
            for (JsonNode part : parts) {
                if (!part.isObject()) throw invalidResponse();
                if (part.has("functionCall")) {
                    if (call != null) throw invalidResponse();
                    call = readCall(part.path("functionCall"));
                } else if (!part.path("thought").asBoolean(false)) {
                    JsonNode text = part.path("text");
                    hasVisibleText |= text.isString() && !text.asString().isBlank();
                }
            }
            if (call == null && !hasVisibleText) throw invalidResponse();
            return Optional.ofNullable(call);
        } catch (JacksonException | IllegalArgumentException e) {
            // Parsing errors may contain snippets of the raw provider response.
            throw invalidResponse();
        }
    }

    private ToolCall readCall(JsonNode function) {
        JsonNode name = function.path("name");
        JsonNode args = function.path("args");
        if (!function.isObject() || !name.isString() || name.asString().isBlank()
                || (!args.isMissingNode() && !args.isObject())) {
            throw invalidResponse();
        }
        return new ToolCall(name.asString(), args.isMissingNode() ? Map.of() : mapper.convertValue(args, ARGUMENTS));
    }

    private static IllegalStateException invalidResponse() {
        return new IllegalStateException("Invalid Gemini tool response");
    }
}
