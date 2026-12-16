// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/evaluation/StylistSmokeRunner.java
package vn.fitora.infrastructure.ai.evaluation;

import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.conversation.ConversationContext;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.core.conversation.Message;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.stylist.FashionStylistAgent;
import vn.fitora.fashion.stylist.StylistProfileProvider;

@Component
@ConditionalOnProperty(name = "fitora.stylist.smoke", havingValue = "true")
class StylistSmokeRunner implements ApplicationRunner {
    private static final List<String> QUESTIONS = List.of(
            "Mai đi phỏng vấn, dưới 800k",
            "Đi cà phê cuối tuần với bạn, thích phong cách tối giản",
            "Gợi ý đồ đi biển cho nam, thoải mái",
            "Dự tiệc cưới, mình là nữ, thích màu pastel",
            "Quần jeans ống rộng phối với áo gì",
            "Mua giúp mình chiếc iPhone");
    private static final long PAUSE_MS = 5000;

    private final LlmClient llm;
    private final EmbeddingClient embeddings;
    private final ProductRetriever retriever;

    StylistSmokeRunner(LlmClient llm, EmbeddingClient embeddings, ProductRetriever retriever) {
        this.llm = llm;
        this.embeddings = embeddings;
        this.retriever = retriever;
    }

    @Override
    public void run(ApplicationArguments args) throws InterruptedException {
        LlmClient logging = new LlmClient() {
            @Override
            public String chat(List<Message> messages) {
                String raw = llm.chat(messages);
                System.out.println("[STYLIST] RAW: " + raw);
                return raw;
            }
        };
        FashionStylistAgent agent = new FashionStylistAgent(logging, embeddings, retriever,
                StylistProfileProvider.NONE);

        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        for (String q : QUESTIONS) {
            System.out.println("\n[STYLIST] Q: " + q);
            AgentRequest request = new AgentRequest(userId, sessionId, q,
                    new ConversationContext(sessionId, userId, List.of()), List.of());
            AgentResponse r = agent.handle(request);
            System.out.println("[STYLIST] type=" + r.type());
            System.out.println("[STYLIST] text=" + r.text());
            System.out.println("[STYLIST] outfit=" + r.data().get("outfit"));
            System.out.println("[STYLIST] metadata=" + r.metadata());
            Thread.sleep(PAUSE_MS);
        }
    }
}