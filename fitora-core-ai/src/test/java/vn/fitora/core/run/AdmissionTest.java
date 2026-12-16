package vn.fitora.core.run;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdmissionTest {
    @Test void stoppingAdmissionInterruptsWorkerAndRejectsNewRun() throws Exception {
        var entered = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        ConversationStore store = new ConversationStore() {
            public void verifyAccess(UUID u, UUID c) { }
            public List<Message> begin(UUID u, UUID c, boolean create, String text, int limit) { return List.of(); }
            public void appendAssistant(UUID u, UUID c, String text) { }
        };
        Agent agent = new Agent() {
            public String name() { return "test"; }
            public Set<String> supportedIntents() { return Set.of("test"); }
            public AgentResponse handle(AgentRequest r) {
                entered.countDown();
                try { new CountDownLatch(1).await(); } catch (InterruptedException ex) { interrupted.countDown(); Thread.currentThread().interrupt(); }
                return new AgentResponse("ok", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store),
                new AgentOrchestrator(List.of(agent), (r, intents) -> "test"), RunTestSupport.observer());
        try (var executor = Executors.newSingleThreadExecutor()) {
            var run = executor.submit(() -> service.chat(UUID.randomUUID(), null, "hold"));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            service.stopAccepting();
            assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> run.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(InstanceUnavailableException.class);
            assertThatThrownBy(() -> service.chat(UUID.randomUUID(), null, "later")).isInstanceOf(InstanceUnavailableException.class);
        }
    }

    @Test void stoppingDuringAttachmentWorkPreventsLaterAgentExecution() throws Exception {
        var entered = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var worker = new AtomicReference<Thread>();
        var routed = new AtomicBoolean();
        ConversationStore store = new ConversationStore() {
            public void verifyAccess(UUID u, UUID c) { }
            public List<Message> begin(UUID u, UUID c, boolean create, String text, int limit) { return List.of(); }
            public void appendAssistant(UUID u, UUID c, String text) { }
        };
        Agent agent = new Agent() {
            public String name() { return "test"; }
            public Set<String> supportedIntents() { return Set.of("test"); }
            public AgentResponse handle(AgentRequest request) { throw new AssertionError("Unexpected agent call"); }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store),
                new AgentOrchestrator(List.of(agent), (r, intents) -> {
                    routed.set(true);
                    return "test";
                }), RunTestSupport.observer());
        UUID user = UUID.randomUUID();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var run = executor.submit(() -> service.chatWithAttachments(user, null, "hold", null, "digest", deadline -> {
                worker.set(Thread.currentThread());
                entered.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    interrupted.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException again) {
                        Thread.currentThread().interrupt();
                    }
                }
                return List.of(new float[1]);
            }));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                service.stopAccepting();
                assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> run.get(5, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(InstanceUnavailableException.class);
                assertThatThrownBy(() -> service.chatWithAttachments(user, null, "new", null, "digest", deadline -> {
                    throw new AssertionError("Unexpected attachment call");
                })).isInstanceOf(InstanceUnavailableException.class);
            } finally {
                release.countDown();
            }
            assertThat(worker.get().join(Duration.ofSeconds(5))).isTrue();
            assertThat(routed).isFalse();
        }
    }

    @Test void failedBeginReleasesTheOnlyPermit() {
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        ConversationStore store = new ConversationStore() {
            public void verifyAccess(UUID u, UUID c) { }
            public List<Message> begin(UUID u, UUID c, boolean create, String text, int limit) {
                if (attempts.getAndIncrement() == 0) throw new IllegalStateException("storage unavailable");
                return List.of(new Message(MessageRole.USER, text, null));
            }
            public void appendAssistant(UUID u, UUID c, String text) { }
        };
        Agent agent = new Agent() {
            public String name() { return "test"; }
            public Set<String> supportedIntents() { return Set.of("test"); }
            public AgentResponse handle(AgentRequest r) { return new AgentResponse("ok", AgentResponseType.TEXT, Map.of(), Map.of()); }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store),
                new AgentOrchestrator(List.of(agent), (r, intents) -> "test"), RunTestSupport.observer(), Duration.ofSeconds(3), 1);
        assertThatThrownBy(() -> service.chat(UUID.randomUUID(), null, "first")).isInstanceOf(IllegalStateException.class);
        assertThat(service.chat(UUID.randomUUID(), null, "second").response().text()).isEqualTo("ok");
    }

    @Test void timedOutWorkerKeepsCapacityUntilItReallyFinishes() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        ConversationStore store = new ConversationStore() {
            public void verifyAccess(UUID u, UUID c) { }
            public List<Message> begin(UUID u, UUID c, boolean create, String text, int limit) { return List.of(new Message(MessageRole.USER, text, null)); }
            public void appendAssistant(UUID u, UUID c, String text) { }
        };
        Agent agent = new Agent() {
            public String name() { return "test"; }
            public Set<String> supportedIntents() { return Set.of("test"); }
            public AgentResponse handle(AgentRequest r) {
                if (r.message().equals("hold")) {
                    entered.countDown();
                    try {
                        boolean done = false;
                        while (!done) try { done = release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                    } finally { stopped.countDown(); }
                }
                return new AgentResponse("ok", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store),
                new AgentOrchestrator(List.of(agent), (r, intents) -> "test"), RunTestSupport.observer(), Duration.ofMillis(300), 1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> service.chat(UUID.randomUUID(), UUID.randomUUID(), "hold"));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> first.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(RunTimedOutException.class);
            assertThatThrownBy(() -> service.chat(UUID.randomUUID(), UUID.randomUUID(), "next")).isInstanceOf(RunOverloadedException.class);
            release.countDown();
            assertThat(stopped.await(5, TimeUnit.SECONDS)).isTrue();
            // The worker's finally releases the permit immediately after handle returns.
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            boolean accepted = false;
            while (!accepted && System.nanoTime() < end) {
                try { accepted = service.chat(UUID.randomUUID(), UUID.randomUUID(), "next").response().text().equals("ok"); }
                catch (RunOverloadedException ignored) { Thread.yield(); }
            }
            assertThat(accepted).isTrue();
        } finally { release.countDown(); }
    }
}
