// fitora-domain-fashion/src/test/java/vn/fitora/fashion/routing/FashionIntentClassifierTest.java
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

class FashionIntentClassifierTest {
    private final AgentRequest request = new AgentRequest(UUID.randomUUID(), UUID.randomUUID(),
            "Phối đồ và tư vấn size", null, null);
    private final Set<String> intents = Set.of("outfit_suggestion", "size_advice");

    @Test
    void asksModelToPrioritizeSizeForMixedRequest() {
        var classifier = new FashionIntentClassifier(messages -> {
            assertThat(messages.get(0).content()).contains("both size advice and outfit suggestions",
                    "choose size_advice");
            return "size_advice";
        });
        assertThat(classifier.classify(request, intents)).isEqualTo("size_advice");
    }

    @Test
    void rejectsUnregisteredOrMalformedOutput() {
        assertThat(new FashionIntentClassifier(messages -> "size_advice\nextra").classify(request, intents))
                .isEqualTo("unknown");
        assertThat(new FashionIntentClassifier(messages -> "general").classify(request, intents))
                .isEqualTo("unknown");
    }

    @Test
    void suppliesConversationHistoryWithoutDuplicatingCurrentMessage() {
        UUID user = UUID.randomUUID(), session = UUID.randomUUID();
        var context = new ConversationContext(session, user,
                List.of(new Message(MessageRole.USER, "Gợi ý phối đồ", null),
                        new Message(MessageRole.ASSISTANT, "Giá bao nhiêu?", null),
                        new Message(MessageRole.USER, "300k", null)));
        var classifier = new FashionIntentClassifier(messages -> {
            assertThat(messages).extracting(Message::content).contains("Gợi ý phối đồ", "Giá bao nhiêu?");
            assertThat(messages.stream().filter(m -> m.content().equals("300k")).count()).isEqualTo(1);
            return "outfit_suggestion";
        });
        assertThat(classifier.classify(new AgentRequest(user, session, "300k", context, null), intents))
                .isEqualTo("outfit_suggestion");
    }

    @Test
    void imageGoesToVisualSearchWithoutCallingModel() {
        var classifier = new FashionIntentClassifier(messages -> {
            throw new AssertionError("LLM must not be called when an image is attached");
        });
        var withImage = new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), "giống cái này", null,
                List.of(new float[768]));
        assertThat(classifier.classify(withImage, Set.of("size_advice", "visual_search")))
                .isEqualTo("visual_search");
    }

    @Test
    void imageIsIgnoredWhenVisualSearchNotRegistered() {
        var classifier = new FashionIntentClassifier(messages -> "size_advice");
        var withImage = new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), "size áo", null,
                List.of(new float[768]));
        assertThat(classifier.classify(withImage, intents)).isEqualTo("size_advice");
    }
}