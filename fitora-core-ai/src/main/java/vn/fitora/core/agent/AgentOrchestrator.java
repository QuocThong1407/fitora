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
    private final InputGuardrail guardrail;

    public AgentOrchestrator(List<Agent> agents, IntentClassifier classifier) {
        this(agents, classifier, InputGuardrail.ALLOW_ALL);
    }

    public AgentOrchestrator(List<Agent> agents, IntentClassifier classifier, InputGuardrail guardrail) {
        if (agents == null || agents.isEmpty()) {
            throw new IllegalArgumentException("At least one agent is required");
        }
        this.classifier = Objects.requireNonNull(classifier, "classifier");
        this.guardrail = guardrail == null ? InputGuardrail.ALLOW_ALL : guardrail;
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
        InputGuardrail.Decision decision;
        try {
            decision = guardrail.evaluate(request);
        } catch (RuntimeException e) {
            if (request.deadline() != null && request.deadline().expired()) throw new RunDeadlineExceededException();
            return new AgentResponse("Xin lỗi, hiện mình chưa thể xử lý yêu cầu. Bạn hãy thử lại sau.",
                    AgentResponseType.TEXT, Map.of(), Map.of("agent", "guardrail", "error", "guardrail_failure"));
        }
        if (decision != null && !decision.allowed()) {
            return new AgentResponse(decision.safeReply(), AgentResponseType.TEXT, Map.of(),
                    Map.of("agent", "guardrail", "blockedReason", decision.reason()));
        }
        if (request.deadline() != null && request.deadline().expired()) throw new RunDeadlineExceededException();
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
