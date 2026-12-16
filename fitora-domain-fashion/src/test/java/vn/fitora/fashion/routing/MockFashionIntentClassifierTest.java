// fitora-domain-fashion/src/test/java/vn/fitora/fashion/routing/MockFashionIntentClassifierTest.java
package vn.fitora.fashion.routing;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.conversation.ConversationContext;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class MockFashionIntentClassifierTest {
    private final MockFashionIntentClassifier classifier = new MockFashionIntentClassifier();
    private final Set<String> intents = Set.of("size_advice", "outfit_suggestion");

    @Test
    void routesKnownRequestsAndPrioritizesSize() {
        assertThat(classify("Tư vấn size áo giúp tôi")).isEqualTo("size_advice");
        assertThat(classify("Gợi ý phối đồ đi chơi")).isEqualTo("outfit_suggestion");
        assertThat(classify("Phối đồ và tư vấn size")).isEqualTo("size_advice");
        assertThat(classify("Xin chào")).isEqualTo("unknown");
    }

    @Test
    void usesEarlierUserIntentForAnUnclearFollowUp() {
        UUID user = UUID.randomUUID(), session = UUID.randomUUID();
        var context = new ConversationContext(session, user, List.of(
                new Message(MessageRole.USER, "Gợi ý phối đồ", null),
                new Message(MessageRole.ASSISTANT, "Bạn muốn giá bao nhiêu?", null),
                new Message(MessageRole.USER, "Dưới 300 nghìn", null)));
        assertThat(classifier.classify(new AgentRequest(user, session, "Dưới 300 nghìn", context, null), intents))
                .isEqualTo("outfit_suggestion");
    }

    @Test
    void imageGoesToVisualSearchWhenRegistered() {
        var withImage = new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), "Tư vấn size áo", null,
                List.of(new float[768]));
        assertThat(classifier.classify(withImage, Set.of("size_advice", "visual_search")))
                .isEqualTo("visual_search");
    }

    @Test
    void imageIsIgnoredWhenVisualSearchNotRegistered() {
        var withImage = new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), "Tư vấn size áo", null,
                List.of(new float[768]));
        assertThat(classifier.classify(withImage, intents)).isEqualTo("size_advice");
    }

    private String classify(String message) {
        return classifier.classify(new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), message, null, null),
                intents);
    }
}