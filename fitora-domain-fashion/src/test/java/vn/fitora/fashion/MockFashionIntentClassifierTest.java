package vn.fitora.fashion;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.AgentRequest;
import static org.assertj.core.api.Assertions.assertThat;

class MockFashionIntentClassifierTest {
    private final MockFashionIntentClassifier classifier = new MockFashionIntentClassifier();
    private final Set<String> intents = Set.of("size_advice", "outfit_suggestion");

    @Test void routesKnownRequestsAndPrioritizesSize() {
        assertThat(classify("Tư vấn size áo giúp tôi")).isEqualTo("size_advice");
        assertThat(classify("Gợi ý phối đồ đi chơi")).isEqualTo("outfit_suggestion");
        assertThat(classify("Phối đồ và tư vấn size")).isEqualTo("size_advice");
        assertThat(classify("Xin chào")).isEqualTo("unknown");
    }

    private String classify(String message) {
        return classifier.classify(new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), message, null, null), intents);
    }
}
