package vn.fitora.core.run;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.conversation.ConversationException;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationServiceTest {
    @Test void observationFailureDoesNotChangeChatResult() {
        ConversationStore store = new ConversationStore() {
            public void verifyAccess(UUID user, UUID session) { }
            public List<Message> begin(UUID user, UUID session, boolean create, String text, int limit) {
                return List.of(new Message(MessageRole.USER, text, null));
            }
            public void appendAssistant(UUID user, UUID session, String text) { }
        };
        Agent agent = new Agent() {
            public String name() { return "test"; }
            public Set<String> supportedIntents() { return Set.of("test"); }
            public AgentResponse handle(AgentRequest r) { return new AgentResponse("ok", AgentResponseType.TEXT, Map.of(), Map.of()); }
        };
        RunObserver broken = new RunObserver() {
            public void started(UUID r, UUID c) { throw new IllegalStateException("metrics failure"); }
            public void finished(UUID r, UUID c, String outcome, String a, String e, long n) { throw new IllegalStateException("metrics failure"); }
            public void busy() { throw new IllegalStateException("metrics failure"); }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store),
                new AgentOrchestrator(List.of(agent), (r, i) -> "test"), broken);
        assertThat(service.chat(UUID.randomUUID(), null, "hello").response().text()).isEqualTo("ok");
    }
    @Test void savesBothMessagesAndIncludesHistoryOnFollowUp() {
        UUID owner = UUID.randomUUID();
        List<Message> stored = new ArrayList<>();
        List<List<Message>> seen = new ArrayList<>();
        ConversationStore store = new ConversationStore() {
            public void verifyAccess(UUID user, UUID session) { }
            public List<Message> begin(UUID user, UUID session, boolean create, String text, int limit) {
                stored.add(new Message(MessageRole.USER, text, null));
                return List.copyOf(stored);
            }
            public void appendAssistant(UUID user, UUID session, String text) {
                stored.add(new Message(MessageRole.ASSISTANT, text, null));
            }
        };
        Agent agent = new Agent() {
            public String name() { return "agent"; }
            public Set<String> supportedIntents() { return Set.of("test"); }
            public AgentResponse handle(AgentRequest request) {
                seen.add(request.context().messages());
                return new AgentResponse("reply", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store), new AgentOrchestrator(List.of(agent), (r, i) -> "test"), RunTestSupport.observer());
        var first = service.chat(owner, null, "first");
        service.chat(owner, first.sessionId(), "second");
        assertThat(stored).extracting(Message::content).containsExactly("first", "reply", "second", "reply");
        assertThat(seen.get(1)).extracting(Message::content).containsExactly("first", "reply", "second");
    }

    @Test void deniedAccessDoesNotCallAgent() {
        ConversationStore store = new ConversationStore() {
            public void verifyAccess(UUID user, UUID session) { throw new ConversationException(ConversationException.Reason.NOT_FOUND); }
            public List<Message> begin(UUID u, UUID s, boolean c, String m, int l) { throw new AssertionError(); }
            public void appendAssistant(UUID u, UUID s, String m) { throw new AssertionError(); }
        };
        var orchestrator = new AgentOrchestrator(List.of(new Agent() {
            public String name() { return "a"; }
            public Set<String> supportedIntents() { return Set.of("a"); }
            public AgentResponse handle(AgentRequest r) { throw new AssertionError(); }
        }), (r, i) -> { throw new AssertionError(); });
        var service = new ConversationService(store, RunTestSupport.runs(store), orchestrator, RunTestSupport.observer());
        assertThatThrownBy(() -> service.chat(UUID.randomUUID(), UUID.randomUUID(), "hello"))
                .isInstanceOf(ConversationException.class);
    }

    @Test void rejectsOverlappingTurnsBeforeAppendingAndReleasesSlot() throws Exception {
        UUID user = UUID.randomUUID(), session = UUID.randomUUID();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var writes = new AtomicInteger();
        ConversationStore store = new ConversationStore() {
            public void verifyAccess(UUID u, UUID s) { }
            public List<Message> begin(UUID u, UUID s, boolean c, String m, int l) {
                writes.incrementAndGet();
                return List.of(new Message(MessageRole.USER, m, null));
            }
            public void appendAssistant(UUID u, UUID s, String m) { }
        };
        Agent agent = new Agent() {
            public String name() { return "test"; }
            public Set<String> supportedIntents() { return Set.of("test"); }
            public AgentResponse handle(AgentRequest r) {
                started.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("timeout"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
                return new AgentResponse("ok", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store), new AgentOrchestrator(List.of(agent), (r, i) -> "test"), RunTestSupport.observer());
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> service.chat(user, session, "first"));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> service.chat(user, session, "second"))
                    .isInstanceOf(ConversationException.class)
                    .extracting(e -> ((ConversationException) e).reason()).isEqualTo(ConversationException.Reason.BUSY);
            assertThat(writes.get()).isEqualTo(1);
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            service.chat(user, session, "third");
            assertThat(writes.get()).isEqualTo(2);
        } finally { release.countDown(); }
    }
}
