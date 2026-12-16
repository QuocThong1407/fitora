package vn.fitora.infrastructure.ai.gemini;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;

final class GeminiGenerateContent {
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
}
