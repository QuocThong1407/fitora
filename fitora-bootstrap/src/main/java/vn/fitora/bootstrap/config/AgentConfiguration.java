// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/config/AgentConfiguration.java
package vn.fitora.bootstrap.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.Agent;
import vn.fitora.core.AgentOrchestrator;
import vn.fitora.fashion.StubAgent;

@Configuration(proxyBeanMethods = false)
class AgentConfiguration {
    @Bean
    Agent stubAgent() {
        return new StubAgent();
    }

    @Bean
    AgentOrchestrator agentOrchestrator(List<Agent> agents) {
        return new AgentOrchestrator(agents);
    }
}