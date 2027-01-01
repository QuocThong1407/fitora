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
import vn.fitora.core.provider.LlmUsageObserver;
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
    private final LlmUsageObserver usageObserver;

    GeminiToolCallingModel(GeminiHttp http, String model) {
        this(http, model, LlmUsageObserver.NOOP);
    }

    GeminiToolCallingModel(GeminiHttp http, String model, LlmUsageObserver usageObserver) {
        this.http = http;
        this.model = model;
        this.usageObserver = usageObserver == null ? LlmUsageObserver.NOOP : usageObserver;
    }

    @Override
    public Optional<ToolCall> chooseTool(List<Message> messages, List<Tool.Definition> allowedTools, Duration timeout) {
        return propose(messages, allowedTools, timeout).map(Proposal::call);
    }

    @Override
    public Optional<Proposal> propose(List<Message> messages, List<Tool.Definition> allowedTools, Duration timeout) {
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
        return parseProposal(request, post(request, timeout));
    }

    private Optional<Proposal> parseProposal(ObjectNode request, String response) {
        try {
            ObjectNode content = readContent(response, "tool_propose");
            JsonNode function = null;
            boolean hasVisibleText = false;
            for (JsonNode part : content.path("parts")) {
                if (!part.isObject()) throw invalidResponse();
                if (part.has("functionCall")) {
                    if (function != null) throw invalidResponse();
                    function = part.path("functionCall");
                } else if (!part.path("thought").asBoolean(false)) {
                    JsonNode text = part.path("text");
                    hasVisibleText |= text.isString() && !text.asString().isBlank();
                }
            }
            if (function == null) {
                if (!hasVisibleText) throw invalidResponse();
                return Optional.empty();
            }
            ToolCall call = readCall(function);
            JsonNode id = function.path("id");
            if (!id.isMissingNode() && (!id.isString() || id.asString().isBlank())) throw invalidResponse();
            String callId = id.isMissingNode() ? null : id.asString();
            return Optional.of(new Proposal(call, Optional.of((output, timeout) ->
                    complete(request, content, call.name(), callId, output, timeout))));
        } catch (JacksonException | IllegalArgumentException e) {
            // Parsing errors may contain snippets of the raw provider response.
            throw invalidResponse();
        }
    }

    private String complete(ObjectNode initialRequest, ObjectNode modelContent, String toolName, String id,
            Map<String, Object> output, Duration timeout) {
        ObjectNode request = initialRequest.deepCopy();
        ArrayNode contents = (ArrayNode) request.path("contents");
        // Preserve the original model turn and opaque signatures on their original parts.
        contents.add(modelContent.deepCopy().put("role", "model"));
        ArrayNode parts = contents.addObject().put("role", "user").putArray("parts");
        ObjectNode response = parts.addObject().putObject("functionResponse").put("name", toolName);
        if (id != null) response.put("id", id);
        response.set("response", mapper.valueToTree(output));
        request.putObject("toolConfig").putObject("functionCallingConfig").put("mode", "NONE");

        String responseBody = post(request, timeout);
        try {
            StringBuilder reply = new StringBuilder();
            for (JsonNode part : readContent(responseBody, "tool_complete").path("parts")) {
                if (!part.isObject() || part.has("functionCall") || part.has("toolCall")) throw invalidResponse();
                JsonNode text = part.path("text");
                if (!part.path("thought").asBoolean(false) && text.isString()) reply.append(text.asString());
            }
            if (reply.toString().isBlank()) throw invalidResponse();
            return reply.toString();
        } catch (JacksonException | IllegalArgumentException e) {
            throw invalidResponse();
        }
    }

    private String post(ObjectNode request, Duration timeout) {
        return http.post(GeminiGenerateContent.PATH, model, mapper.writeValueAsString(request), timeout);
    }

    private ObjectNode readContent(String response, String operation) {
        if (response == null || response.isBlank()) throw invalidResponse();
        JsonNode root = mapper.readTree(response);
        GeminiGenerateContent.reportUsage(root, model, operation, usageObserver);
        JsonNode candidates = root.path("candidates");
        if (!candidates.isArray() || candidates.size() != 1) throw invalidResponse();
        JsonNode candidate = candidates.path(0);
        if (!"STOP".equals(candidate.path("finishReason").asString(""))
                || !(candidate.path("content") instanceof ObjectNode content) || !content.path("parts").isArray()) {
            throw invalidResponse();
        }
        return content;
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
