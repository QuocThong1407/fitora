// fitora-core-ai/src/main/java/vn/fitora/core/agent/Agent.java
package vn.fitora.core.agent;

import java.util.Set;

public interface Agent {
    String name();

    Set<String> supportedIntents();

    AgentResponse handle(AgentRequest request);

    default AgentResponse handle(AgentRequest request, AgentStreamSink sink) {
        return handle(request);
    }
}