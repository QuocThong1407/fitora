// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/config/AgentConfiguration.java
package vn.fitora.bootstrap.config;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import java.time.Duration;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.InputGuardrail;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.core.agent.IntentClassifier;
import vn.fitora.core.run.ConversationService;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.run.RunStore;
import vn.fitora.core.run.RunObserver;
import vn.fitora.core.tool.Tool;
import vn.fitora.core.tool.ToolCallingModel;
import vn.fitora.core.tool.ToolObserver;
import vn.fitora.core.tool.ToolRuntime;
import vn.fitora.fashion.routing.FashionIntentClassifier;
import vn.fitora.fashion.routing.MockFashionIntentClassifier;
import vn.fitora.fashion.catalog.CatalogSearch;
import vn.fitora.fashion.catalog.CatalogSearchTool;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.fit.FitAdvisorAgent;
import vn.fitora.fashion.fit.MeasurementProvider;
import vn.fitora.fashion.fit.SizeChartProvider;
import vn.fitora.fashion.stylist.FashionStylistAgent;
import vn.fitora.fashion.stylist.CatalogStylistAgent;
import vn.fitora.fashion.stylist.StylistProfileProvider;
import vn.fitora.infrastructure.stylist.JdbcStylistProfileProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.fitora.fashion.visual.VisualSearchAgent;

@Configuration(proxyBeanMethods = false)
class AgentConfiguration {
    @Bean
    StylistProfileProvider stylistProfileProvider(JdbcTemplate jdbc) {
        return new JdbcStylistProfileProvider(jdbc);
    }

    @Bean
    @Order(1)
    @ConditionalOnProperty(name = "fitora.tools.catalog.enabled", havingValue = "false", matchIfMissing = true)
    Agent fashionStylistAgent(LlmClient llm, EmbeddingClient embeddings, ProductRetriever retriever,
            StylistProfileProvider profiles) {
        return new FashionStylistAgent(llm, embeddings, retriever, profiles);
    }

    @Bean
    @ConditionalOnProperty(name = "fitora.tools.catalog.enabled", havingValue = "true")
    CatalogSearchTool catalogSearchTool(CatalogSearch catalog) {
        return new CatalogSearchTool(catalog);
    }

    @Bean
    @ConditionalOnProperty(name = "fitora.tools.catalog.enabled", havingValue = "true")
    ToolRuntime toolRuntime(List<Tool<?, ?>> tools, ToolObserver observer) {
        return new ToolRuntime(tools, Map.of(FashionStylistAgent.NAME, Set.of(CatalogSearchTool.NAME)), observer);
    }

    @Bean
    @Order(1)
    @ConditionalOnProperty(name = "fitora.tools.catalog.enabled", havingValue = "true")
    Agent catalogStylistAgent(ToolRuntime tools, ToolCallingModel model) {
        return new CatalogStylistAgent(tools, model);
    }

    @Bean
    @Order(3)
    Agent fitAdvisorAgent(EmbeddingClient embeddings, ProductRetriever retriever,
            SizeChartProvider charts, MeasurementProvider measurements) {
        return new FitAdvisorAgent(embeddings, retriever, charts, measurements);
    }

    @Bean
    @Order(4)
    Agent visualSearchAgent(@Qualifier("visualProductRetriever") ProductRetriever visualRetriever) {
        return new VisualSearchAgent(visualRetriever);
    }

    @Bean
    @ConditionalOnProperty(name = "fitora.llm.provider", havingValue = "mock", matchIfMissing = true)
    IntentClassifier mockIntentClassifier() {
        return new MockFashionIntentClassifier();
    }

    @Bean
    @ConditionalOnProperty(name = "fitora.llm.provider", havingValue = "gemini")
    IntentClassifier llmIntentClassifier(LlmClient llm) {
        return new FashionIntentClassifier(llm);
    }

    @Bean
    @ConditionalOnMissingBean
    InputGuardrail inputGuardrail() {
        return InputGuardrail.ALLOW_ALL;
    }

    @Bean
    AgentOrchestrator agentOrchestrator(List<Agent> agents, IntentClassifier classifier, InputGuardrail guardrail) {
        return new AgentOrchestrator(agents, classifier, guardrail);
    }

    @Bean
    ConversationService conversationService(ConversationStore store, RunStore runs, AgentOrchestrator orchestrator,
            RunObserver observer,
            @Value("${fitora.run.timeout:60s}") Duration timeout,
            @Value("${fitora.run.capacity:10}") int capacity) {
        return new ConversationService(store, runs, orchestrator, observer, timeout, capacity);
    }
}
