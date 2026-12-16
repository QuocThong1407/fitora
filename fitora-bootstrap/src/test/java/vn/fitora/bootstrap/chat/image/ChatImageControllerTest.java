// fitora-bootstrap/src/test/java/vn/fitora/bootstrap/chat/image/ChatImageControllerTest.java
package vn.fitora.bootstrap.chat.image;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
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
import vn.fitora.infrastructure.ai.ImageEmbedder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ChatImageController.class)
@Import({ SecurityConfiguration.class, ApiExceptionHandler.class, ChatExceptionHandler.class,
        ImageUploadExceptionHandler.class, ImageUploadService.class, ChatImageControllerTest.TestBeans.class })
class ChatImageControllerTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    org.springframework.security.oauth2.jwt.JwtDecoder jwtDecoder;
    private static final String USER_ID = "11111111-1111-1111-1111-111111111111";
    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0 };
    private static final AtomicReference<Integer> SEEN_ATTACHMENTS = new AtomicReference<>();

    @Autowired
    private MockMvc mvc;

    @Test
    void validImageReachesAgentAsVector() throws Exception {
        SEEN_ATTACHMENTS.set(null);
        mvc.perform(multipart("/api/chat/image")
                .file(new MockMultipartFile("image", "a.png", "image/png", PNG))
                .with(jwt().jwt(t -> t.subject(USER_ID))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agent").value("test-agent"));
        assertThat(SEEN_ATTACHMENTS.get()).isEqualTo(1);
    }

    @Test
    void wrongTypeIsRejectedByContentNotByDeclaredMime() throws Exception {
        mvc.perform(multipart("/api/chat/image")
                .file(new MockMultipartFile("image", "a.png", "image/png", "not an image".getBytes()))
                .with(jwt().jwt(t -> t.subject(USER_ID))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMAGE_UNSUPPORTED_TYPE"));
    }

    @Test
    void emptyImageIsRejected() throws Exception {
        mvc.perform(multipart("/api/chat/image")
                .file(new MockMultipartFile("image", "a.png", "image/png", new byte[0]))
                .with(jwt().jwt(t -> t.subject(USER_ID))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMAGE_REQUIRED"));
    }

    @Test
    void oversizedImageIsRejected() throws Exception {
        byte[] big = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(PNG, 0, big, 0, PNG.length);
        mvc.perform(multipart("/api/chat/image")
                .file(new MockMultipartFile("image", "a.png", "image/png", big))
                .with(jwt().jwt(t -> t.subject(USER_ID))))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
    }

    @Test
    void missingImagePartIsBadRequest() throws Exception {
        mvc.perform(multipart("/api/chat/image").param("message", "hi")
                .with(jwt().jwt(t -> t.subject(USER_ID))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMAGE_REQUIRED"));
    }

    @Test
    void withoutTokenIsUnauthorized() throws Exception {
        mvc.perform(multipart("/api/chat/image")
                .file(new MockMultipartFile("image", "a.png", "image/png", PNG)))
                .andExpect(status().isUnauthorized());
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        ImageEmbedder imageEmbedder() {
            return (data, mime, deadline) -> new float[768];
        }

        @Bean
        ConversationService conversationService(AgentOrchestrator orchestrator) {
            ConversationStore store = new ConversationStore() {
                public void verifyAccess(UUID user, UUID session) {
                }

                public List<Message> begin(UUID user, UUID session, boolean create, String text, int limit) {
                    return List.of(new Message(MessageRole.USER, text, null));
                }

                public void appendAssistant(UUID user, UUID session, String text) {
                }
            };
            var runs = new vn.fitora.core.run.RunStore() {
                public List<Message> begin(UUID u, UUID c, UUID r, boolean create, String m, int l) {
                    return store.begin(u, c, create, m, l);
                }

                public List<Message> begin(UUID u, UUID c, UUID r, boolean create, String m, int l, UUID requestId,
                        String hash) {
                    return begin(u, c, r, create, m, l);
                }

                public void complete(UUID u, UUID c, UUID r, String a, String m) {
                    store.appendAssistant(u, c, m);
                }

                public void fail(UUID u, UUID c, UUID r, String a, String e) {
                }

                public void timeout(UUID u, UUID c, UUID r) {
                }

                public java.util.Optional<Run> find(UUID u, UUID r) {
                    return java.util.Optional.empty();
                }

                public java.util.Optional<RequestMatch> findRequest(UUID u, UUID r) {
                    return java.util.Optional.empty();
                }

                public int interruptRunning() {
                    return 0;
                }
            };
            var observer = new vn.fitora.core.run.RunObserver() {
                public void started(UUID r, UUID c) {
                }

                public void finished(UUID r, UUID c, String outcome, String a, String e, long n) {
                }

                public void busy() {
                }
            };
            return new ConversationService(store, runs, orchestrator, observer);
        }

        @Bean
        AgentOrchestrator agentOrchestrator() {
            return new AgentOrchestrator(List.of(new Agent() {
                public String name() {
                    return "test-agent";
                }

                public Set<String> supportedIntents() {
                    return Set.of("visual_search");
                }

                public AgentResponse handle(AgentRequest request) {
                    SEEN_ATTACHMENTS.set(request.attachments().size());
                    return new AgentResponse("ok", AgentResponseType.TEXT, Map.of(), Map.of("agent", "test-agent"));
                }
            }), (r, intents) -> "visual_search");
        }
    }
}
