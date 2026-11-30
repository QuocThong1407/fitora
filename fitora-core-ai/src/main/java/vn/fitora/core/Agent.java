// fitora-core-ai/src/main/java/vn/fitora/core/Agent.java
package vn.fitora.core;

import java.util.Set;

public interface Agent {
    String name();

    Set<String> supportedIntents();

    AgentResponse handle(AgentRequest request);
}