// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/mock/MockLlmClient.java
package vn.fitora.infrastructure.ai.mock;

import java.util.List;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;

public class MockLlmClient implements LlmClient {
    @Override
    public String chat(List<Message> messages) {
        boolean stylistPrompt = messages.stream().anyMatch(m -> m.role() == MessageRole.SYSTEM
                && m.content().contains("Bạn là Fitora Stylist"));
        if (stylistPrompt) {
            return "{\"message\":\"Đây là câu trả lời giả lập; chưa có gợi ý sản phẩm.\",\"outfit\":[]}";
        }
        String last = messages.stream()
                .filter(m -> m.role() == MessageRole.USER)
                .reduce((a, b) -> b)
                .map(Message::content)
                .orElse("");
        return "[mock] " + last;
    }
}
