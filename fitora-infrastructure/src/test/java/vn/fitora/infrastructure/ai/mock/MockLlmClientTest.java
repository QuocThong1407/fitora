package vn.fitora.infrastructure.ai.mock;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import static org.assertj.core.api.Assertions.assertThat;

class MockLlmClientTest {
    @Test void returnsAValidEmptyStylistResponseWithoutInventingProducts() {
        var mock = new MockLlmClient();
        String result = mock.chat(List.of(new Message(MessageRole.SYSTEM, "Bạn là Fitora Stylist", null),
                new Message(MessageRole.USER, "Phối đồ", null)));
        assertThat(result).contains("\"outfit\":[]", "giả lập");
    }

    @Test void preservesEchoForOtherWorkflows() {
        assertThat(new MockLlmClient().chat(List.of(new Message(MessageRole.USER, "hello", null))))
                .isEqualTo("[mock] hello");
    }
}
