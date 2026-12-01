package vn.fitora.fashion;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.AgentRequest;
import static org.assertj.core.api.Assertions.assertThat;

class FashionIntentClassifierTest {
    private final AgentRequest request = new AgentRequest(UUID.randomUUID(), UUID.randomUUID(),
            "Phối đồ và tư vấn size", null, null);
    private final Set<String> intents = Set.of("outfit_suggestion", "size_advice");

    @Test void asksModelToPrioritizeSizeForMixedRequest() {
        var classifier = new FashionIntentClassifier(messages -> {
            assertThat(messages.get(0).content()).contains("both size advice and outfit suggestions", "choose size_advice");
            return "size_advice";
        });
        assertThat(classifier.classify(request, intents)).isEqualTo("size_advice");
    }

    @Test void rejectsUnregisteredOrMalformedOutput() {
        assertThat(new FashionIntentClassifier(messages -> "size_advice\nextra").classify(request, intents))
                .isEqualTo("unknown");
        assertThat(new FashionIntentClassifier(messages -> "general").classify(request, intents))
                .isEqualTo("unknown");
    }
}
