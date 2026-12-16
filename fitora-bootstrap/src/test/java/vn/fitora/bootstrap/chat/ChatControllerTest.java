// fitora-bootstrap/src/test/java/vn/fitora/bootstrap/chat/ChatControllerTest.java
package vn.fitora.bootstrap.chat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import vn.fitora.bootstrap.chat.error.ChatExceptionHandler;
import vn.fitora.bootstrap.error.ApiExceptionHandler;
import vn.fitora.bootstrap.security.SecurityConfiguration;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.run.ConversationService;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@WebMvcTest(controllers = ChatController.class)
@Import({ SecurityConfiguration.class, ApiExceptionHandler.class, ChatExceptionHandler.class, ChatControllerTest.TestAgents.class })
@TestPropertySource(properties = "fitora.security.dev-user-header=true")
class ChatControllerTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    org.springframework.security.oauth2.jwt.JwtDecoder jwtDecoder;
    private static final String USER_ID = "11111111-1111-1111-1111-111111111111";

    @Autowired
    private MockMvc mvc;

    @Test
    void returnsReplyAndGeneratesSessionId() throws Exception {
        mvc.perform(post("/api/chat").with(jwt().jwt(token -> token.subject(USER_ID)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").isNotEmpty())
                .andExpect(jsonPath("$.runId").isNotEmpty())
                .andExpect(jsonPath("$.agent").value("test-agent"))
                .andExpect(jsonPath("$.reply").value("echo:hi"));
    }

    @Test
    void keepsProvidedSessionId() throws Exception {
        UUID session = UUID.randomUUID();
        mvc.perform(post("/api/chat").with(jwt().jwt(token -> token.subject(USER_ID)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sessionId\":\"" + session + "\",\"message\":\"hi\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(session.toString()));
    }

    @Test
    void missingHeaderIsUnauthorized() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidHeaderIsUnauthorized() throws Exception {
        mvc.perform(post("/api/chat").header("X-User-Id", "not-a-uuid")
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void blankMessageIsBadRequest() throws Exception {
        mvc.perform(post("/api/chat").with(jwt().jwt(token -> token.subject(USER_ID)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void tooLongMessageIsBadRequest() throws Exception {
        String longMessage = "a".repeat(4001);
        mvc.perform(post("/api/chat").with(jwt().jwt(token -> token.subject(USER_ID)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"" + longMessage + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void malformedBodyIsBadRequest() throws Exception {
        mvc.perform(post("/api/chat").with(jwt().jwt(token -> token.subject(USER_ID)))
                .contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @TestConfiguration
    static class TestAgents {
        @Bean
        ConversationService conversationService(AgentOrchestrator orchestrator) {
            ConversationStore store = new ConversationStore() {
                public void verifyAccess(UUID user, UUID session) { }
                public List<Message> begin(UUID user, UUID session, boolean create, String text, int limit) {
                    return List.of(new Message(MessageRole.USER, text, null));
                }
                public void appendAssistant(UUID user, UUID session, String text) { }
            };
            var runs = new vn.fitora.core.run.RunStore() {
                public List<Message> begin(UUID u, UUID c, UUID r, boolean create, String m, int l) { return store.begin(u, c, create, m, l); }
                public List<Message> begin(UUID u, UUID c, UUID r, boolean create, String m, int l, UUID requestId, String hash) { return begin(u,c,r,create,m,l); }
                public void complete(UUID u, UUID c, UUID r, String a, String m) { store.appendAssistant(u, c, m); }
                public void fail(UUID u, UUID c, UUID r, String a, String e) { }
                public void timeout(UUID u, UUID c, UUID r) { }
                public java.util.Optional<Run> find(UUID u, UUID r) { return java.util.Optional.empty(); }
                public java.util.Optional<RequestMatch> findRequest(UUID u, UUID r) { return java.util.Optional.empty(); }
                public int interruptRunning() { return 0; }
            };
            var observer = new vn.fitora.core.run.RunObserver() {
                public void started(UUID r, UUID c) { }
                public void finished(UUID r, UUID c, String outcome, String a, String e, long n) { }
                public void busy() { }
            };
            return new ConversationService(store, runs, orchestrator, observer);
        }
        @Bean
        AgentOrchestrator agentOrchestrator() {
            return new AgentOrchestrator(List.of(new Agent() {
                @Override
                public String name() {
                    return "test-agent";
                }

                @Override
                public Set<String> supportedIntents() {
                    return Set.of("general");
                }

                @Override
                public AgentResponse handle(AgentRequest request) {
                    return new AgentResponse("echo:" + request.message(), AgentResponseType.TEXT,
                            Map.of(), Map.of("agent", "test-agent"));
                }
            }), (r, intents) -> "general");
        }
    }
}
