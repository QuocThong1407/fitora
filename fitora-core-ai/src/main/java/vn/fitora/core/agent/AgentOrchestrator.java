// fitora-core-ai/src/main/java/vn/fitora/core/agent/AgentOrchestrator.java
package vn.fitora.core.agent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import vn.fitora.core.execution.RunDeadlineExceededException;

/** Routes a request to the agent registered for the classified intent. */
public class AgentOrchestrator {
    private final Map<String, Agent> agentsByIntent = new LinkedHashMap<>();
    private final IntentClassifier classifier;

    public AgentOrchestrator(List<Agent> agents, IntentClassifier classifier) {
        if (agents == null || agents.isEmpty()) {
            throw new IllegalArgumentException("At least one agent is required");
        }
        this.classifier = Objects.requireNonNull(classifier, "classifier");
        for (Agent agent : agents) {
            for (String intent : agent.supportedIntents()) {
                if (intent == null || intent.isBlank() || agentsByIntent.putIfAbsent(intent, agent) != null) {
                    throw new IllegalArgumentException("Invalid or duplicate intent: " + intent);
                }
            }
        }
    }

    public AgentResponse handle(AgentRequest request) {
        return handle(request, AgentStreamSink.NOOP);
    }

    public AgentResponse handle(AgentRequest request, AgentStreamSink sink) {
        Objects.requireNonNull(request, "request");
        AgentStreamSink events = sink == null ? AgentStreamSink.NOOP : sink;
        events.progress("routing", "router");
        String intent;
        try {
            intent = classifier.classify(request, Set.copyOf(agentsByIntent.keySet()));
        } catch (RuntimeException e) {
            if (request.deadline() != null && request.deadline().expired()) throw new RunDeadlineExceededException();
            return new AgentResponse("Xin lỗi, hiện mình chưa thể xử lý yêu cầu. Bạn hãy thử lại sau.",
                    AgentResponseType.TEXT, Map.of(), Map.of("agent", "router", "error", "classifier_failure"));
        }
        if (request.deadline() != null && request.deadline().expired()) throw new RunDeadlineExceededException();
        Agent agent = intent == null ? null : agentsByIntent.get(intent);
        if (agent == null) {
            return new AgentResponse("Bạn muốn được tư vấn size hay gợi ý phối đồ?",
                    AgentResponseType.TEXT, Map.of(), Map.of("agent", "router"));
        }
        AgentResponse response = agent.handle(request, events);
        Map<String, Object> metadata = new LinkedHashMap<>(response.metadata());
        metadata.put("agent", agent.name());
        return new AgentResponse(response.text(), response.type(), response.data(), metadata);
    }
}
