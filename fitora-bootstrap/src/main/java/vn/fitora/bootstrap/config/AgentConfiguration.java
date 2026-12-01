// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/config/AgentConfiguration.java
package vn.fitora.bootstrap.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import vn.fitora.core.Agent;
import vn.fitora.core.AgentOrchestrator;
import vn.fitora.core.EmbeddingClient;
import vn.fitora.core.LlmClient;
import vn.fitora.fashion.StubAgent;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.fit.FitAdvisorAgent;
import vn.fitora.fashion.fit.MeasurementProvider;
import vn.fitora.fashion.fit.SizeChartProvider;
import vn.fitora.fashion.stylist.FashionStylistAgent;
import vn.fitora.fashion.stylist.StylistProfileProvider;

@Configuration(proxyBeanMethods = false)
class AgentConfiguration {
    @Bean
    @Order(1)
    Agent fashionStylistAgent(LlmClient llm, EmbeddingClient embeddings, ProductRetriever retriever) {
        return new FashionStylistAgent(llm, embeddings, retriever, StylistProfileProvider.NONE);
    }

    @Bean
    @Order(2)
    Agent stubAgent() {
        return new StubAgent();
    }

    // Order(3): AgentOrchestrator hiện hardcode get(0) nên không ảnh hưởng luồng
    // Stylist.
    // Chỉ gọi được qua /api/chat khi làm router (intent "size_advice").
    @Bean
    @Order(3)
    Agent fitAdvisorAgent(EmbeddingClient embeddings, ProductRetriever retriever,
            SizeChartProvider charts, MeasurementProvider measurements) {
        return new FitAdvisorAgent(embeddings, retriever, charts, measurements);
    }

    @Bean
    AgentOrchestrator agentOrchestrator(List<Agent> agents) {
        return new AgentOrchestrator(agents);
    }
}