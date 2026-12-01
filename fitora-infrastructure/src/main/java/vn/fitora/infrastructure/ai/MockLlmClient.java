// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/MockLlmClient.java
package vn.fitora.infrastructure.ai;

import java.util.List;
import vn.fitora.core.LlmClient;
import vn.fitora.core.Message;
import vn.fitora.core.MessageRole;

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
