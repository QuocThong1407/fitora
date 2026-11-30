// fitora-core-ai/src/main/java/vn/fitora/core/AgentOrchestrator.java
package vn.fitora.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Plain Java orchestrator. Routing is hardcoded to the first agent until the
 * intent router exists.
 */
public class AgentOrchestrator {
    private final Agent defaultAgent;
    private final Map<String, Agent> agentsByIntent = new LinkedHashMap<>();

    public AgentOrchestrator(List<Agent> agents) {
        if (agents == null || agents.isEmpty()) {
            throw new IllegalArgumentException("At least one agent is required");
        }
        this.defaultAgent = agents.get(0);
        for (Agent agent : agents) {
            for (String intent : agent.supportedIntents()) {
                agentsByIntent.putIfAbsent(intent, agent);
            }
        }
    }

    public AgentResponse handle(AgentRequest request) {
        Objects.requireNonNull(request, "request");
        return defaultAgent.handle(request);
    }
}