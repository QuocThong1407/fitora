// fitora-core-ai/src/test/java/vn/fitora/core/agent/AgentOrchestratorTest.java
package vn.fitora.core.agent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentOrchestratorTest {
    private static final UUID USER = UUID.randomUUID();
    private static final UUID SESSION = UUID.randomUUID();

    @Test
    void routesToFirstAgent() {
        AgentOrchestrator orchestrator = new AgentOrchestrator(
                List.of(new FakeAgent("first")), (r, intents) -> "general");

        AgentResponse response = orchestrator.handle(request("hi"));

        assertThat(response.text()).isEqualTo("first:hi");
        assertThat(response.type()).isEqualTo(AgentResponseType.TEXT);
    }

    @Test
    void rejectsMissingAgents() {
        assertThatThrownBy(() -> new AgentOrchestrator(List.of(), (r, i) -> "general")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgentOrchestrator(null, (r, i) -> "general")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullRequest() {
        AgentOrchestrator orchestrator = new AgentOrchestrator(List.of(new FakeAgent("first")), (r, i) -> "general");
        assertThatThrownBy(() -> orchestrator.handle(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void requestDefaultsContextAndAttachments() {
        AgentRequest request = new AgentRequest(USER, SESSION, "hi", null, null);

        assertThat(request.attachments()).isEmpty();
        assertThat(request.context().sessionId()).isEqualTo(SESSION);
        assertThat(request.context().userId()).isEqualTo(USER);
        assertThat(request.context().messages()).isEmpty();
    }

    private static AgentRequest request(String message) {
        return new AgentRequest(USER, SESSION, message, null, List.of());
    }

    private record FakeAgent(String name) implements Agent {
        @Override
        public Set<String> supportedIntents() {
            return Set.of("general");
        }

        @Override
        public AgentResponse handle(AgentRequest request) {
            return new AgentResponse(name + ":" + request.message(), AgentResponseType.TEXT, Map.of(), Map.of());
        }
    }
}
