// fitora-domain-fashion/src/main/java/vn/fitora/fashion/StubAgent.java
package vn.fitora.fashion;

import java.util.Map;
import java.util.Set;
import vn.fitora.core.Agent;
import vn.fitora.core.AgentRequest;
import vn.fitora.core.AgentResponse;
import vn.fitora.core.AgentResponseType;

/** Fixed-answer placeholder until the Fashion Stylist Agent exists. */
public class StubAgent implements Agent {
    public static final String NAME = "stub-agent";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Set<String> supportedIntents() {
        return Set.of("general");
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        return new AgentResponse(
                "Xin chào! Mình là trợ lý thời trang FITORA (bản thử nghiệm).",
                AgentResponseType.TEXT,
                Map.of(),
                Map.of("agent", NAME));
    }
}