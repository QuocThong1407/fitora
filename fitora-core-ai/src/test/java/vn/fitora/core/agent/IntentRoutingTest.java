package vn.fitora.core.agent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IntentRoutingTest {
    private final AgentRequest request = new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), "test", null, null);
    private final Agent stylist = agent("stylist", "outfit_suggestion");
    private final Agent fit = agent("fit", "size_advice");

    @Test void choosesRegisteredIntentAndPassesRequest() {
        var router = new AgentOrchestrator(List.of(stylist, fit), (r, intents) -> "size_advice");
        assertThat(router.handle(request).text()).isEqualTo("fit:test");
    }

    @Test void unknownIntentDoesNotInvokeAnAgent() {
        var router = new AgentOrchestrator(List.of(stylist, fit), (r, intents) -> "unknown");
        assertThat(router.handle(request).metadata()).containsEntry("agent", "router");
    }

    @Test void duplicateIntentIsRejected() {
        assertThatThrownBy(() -> new AgentOrchestrator(List.of(stylist, agent("other", "outfit_suggestion")),
                (r, intents) -> "unknown")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void classifierFailureReturnsSafeResponseWithoutCallingAgent() {
        var router = new AgentOrchestrator(List.of(stylist, fit), (r, intents) -> {
            throw new IllegalStateException("secret provider details");
        });
        assertThat(router.handle(request).text()).doesNotContain("secret");
        assertThat(router.handle(request).metadata()).containsEntry("agent", "router");
    }

    private static Agent agent(String name, String intent) {
        return new Agent() {
            public String name() { return name; }
            public Set<String> supportedIntents() { return Set.of(intent); }
            public AgentResponse handle(AgentRequest request) {
                return new AgentResponse(name + ":" + request.message(), AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
    }
}
