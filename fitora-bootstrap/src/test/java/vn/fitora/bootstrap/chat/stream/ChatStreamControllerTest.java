package vn.fitora.bootstrap.chat.stream;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.fitora.bootstrap.chat.error.ChatExceptionHandler;
import vn.fitora.bootstrap.error.ApiExceptionHandler;
import vn.fitora.bootstrap.security.SecurityConfiguration;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.run.ConversationService;
import vn.fitora.core.run.RunObserver;
import vn.fitora.core.run.RunStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ChatStreamController.class)
@Import({ SecurityConfiguration.class, ApiExceptionHandler.class, ChatExceptionHandler.class,
        ChatStreamControllerTest.TestConfig.class })
class ChatStreamControllerTest {
    @MockitoBean
    JwtDecoder jwtDecoder;
    private static final String USER_ID = "11111111-1111-1111-1111-111111111111";

    @Autowired
    private MockMvc mvc;

    @Test
    void streamsSseEventsWithExpectedHeaders() throws Exception {
        MvcResult result = mvc.perform(post("/api/chat/stream")
                        .with(jwt().jwt(token -> token.subject(USER_ID)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hi\"}"))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-cache"))
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andReturn();

        // SseEmitter(0L) uses no servlet timeout, so wait explicitly for async completion in MockMvc.
        result.getAsyncResult(5000);
        MvcResult completed = mvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = completed.getResponse().getContentType();
        assertThat(contentType).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
        String body = completed.getResponse().getContentAsString();
        assertThat(body).contains("event:run_started", "event:content", "event:completed", "echo:hi");
    }

    @Test
    void unauthorizedWithoutToken() throws Exception {
        mvc.perform(post("/api/chat/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hi\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void blankMessageIsBadRequestBeforeStreamOpens() throws Exception {
        mvc.perform(post("/api/chat/stream")
                        .with(jwt().jwt(token -> token.subject(USER_ID)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void malformedJsonIsBadRequestBeforeStreamOpens() throws Exception {
        mvc.perform(post("/api/chat/stream")
                        .with(jwt().jwt(token -> token.subject(USER_ID)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @TestConfiguration
    static class TestConfig {
        @Bean
        RunObserver runObserver() {
            return new RunObserver() {
                public void started(UUID r, UUID c) { }
                public void finished(UUID r, UUID c, String o, String a, String e, long n) { }
                public void busy() { }
            };
        }

        @Bean
        ConversationService conversationService(RunObserver observer) {
            ConversationStore store = new ConversationStore() {
                public void verifyAccess(UUID user, UUID session) { }
                public List<Message> begin(UUID user, UUID session, boolean create, String text, int limit) {
                    return List.of(new Message(MessageRole.USER, text, null));
                }
                public void appendAssistant(UUID user, UUID session, String text) { }
            };
            RunStore runs = new RunStore() {
                public List<Message> begin(UUID u, UUID c, UUID r, boolean cr, String m, int l) {
                    return store.begin(u, c, cr, m, l);
                }
                public List<Message> begin(UUID u, UUID c, UUID r, boolean cr, String m, int l, UUID q, String h) {
                    return begin(u, c, r, cr, m, l);
                }
                public void complete(UUID u, UUID c, UUID r, String a, String m) { }
                public void fail(UUID u, UUID c, UUID r, String a, String e) { }
                public void timeout(UUID u, UUID c, UUID r) { }
                public Optional<Run> find(UUID u, UUID r) { return Optional.empty(); }
                public Optional<RequestMatch> findRequest(UUID u, UUID q) { return Optional.empty(); }
                public int interruptRunning() { return 0; }
            };
            Agent agent = new Agent() {
                public String name() { return "test-agent"; }
                public Set<String> supportedIntents() { return Set.of("test"); }
                public AgentResponse handle(AgentRequest request) {
                    return new AgentResponse("echo:" + request.message(), AgentResponseType.TEXT, Map.of(), Map.of());
                }
            };
            return new ConversationService(store, runs, new AgentOrchestrator(List.of(agent), (r, i) -> "test"), observer);
        }
    }
}
