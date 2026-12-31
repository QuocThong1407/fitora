package vn.fitora.core.run;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.agent.AgentStreamSink;
import vn.fitora.core.conversation.ConversationException;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationStreamTest {

    @Test
    void emitsOrderedEventsAndCommitsBeforeCompleted() throws Exception {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        List<RunEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch finished = new CountDownLatch(1);
        CountDownLatch doneEvent = new CountDownLatch(1);

        ConversationStore store = inMemoryStore();
        RunStore runs = new RecordingRunStore(store) {
            @Override
            public void complete(UUID u, UUID c, UUID r, String a, String m) {
                order.add("db_complete");
                super.complete(u, c, r, a, m);
            }
        };
        Agent agent = new Agent() {
            @Override public String name() { return "stylist"; }
            @Override public Set<String> supportedIntents() { return Set.of("outfit"); }
            @Override public AgentResponse handle(AgentRequest r) { throw new AssertionError(); }
            @Override public AgentResponse handle(AgentRequest r, AgentStreamSink sink) {
                sink.progress("tool_running", name());
                sink.content("part-1 ");
                sink.progress("generating", name());
                sink.content("part-2");
                return new AgentResponse("part-1 part-2", AgentResponseType.PRODUCT_LIST,
                        Map.of("count", 1), Map.of());
            }
        };
        var observer = new RecordingObserver(finished);
        var service = new ConversationService(store, runs,
                new AgentOrchestrator(List.of(agent), (r, i) -> "outfit"), observer);

        var admitted = service.admit(UUID.randomUUID(), null, "find shirt", null);
        service.startStream(admitted, event -> {
            events.add(event);
            if (event instanceof RunEvent.Completed) {
                order.add("event_completed");
                doneEvent.countDown();
            }
        });

        assertThat(doneEvent.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(order).containsExactly("db_complete", "event_completed");
        assertThat(events).extracting(e -> e.getClass().getSimpleName())
                .containsExactly("Started", "Progress", "Progress", "Content", "Progress", "Content", "Completed");
        assertThat(((RunEvent.Content) events.get(3)).sequence()).isEqualTo(1);
        assertThat(((RunEvent.Content) events.get(5)).sequence()).isEqualTo(2);
        assertThat(((RunEvent.Completed) events.get(6)).reply()).isEqualTo("part-1 part-2");
        assertThat(observer.firstEventCalls).hasValue(1);
        assertThat(observer.firstContentCalls).hasValue(1);
    }

    @Test
    void nonStreamingAgentEmitsFallbackContentBeforeCompleted() throws Exception {
        List<RunEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch finished = new CountDownLatch(1);
        ConversationStore store = inMemoryStore();
        Agent agent = new Agent() {
            @Override public String name() { return "legacy"; }
            @Override public Set<String> supportedIntents() { return Set.of("size"); }
            @Override public AgentResponse handle(AgentRequest r) {
                return new AgentResponse("size M", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store),
                new AgentOrchestrator(List.of(agent), (r, i) -> "size"), new RecordingObserver(finished));

        var admitted = service.admit(UUID.randomUUID(), null, "size?", null);
        service.startStream(admitted, events::add);
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events).extracting(e -> e.getClass().getSimpleName())
                .containsExactly("Started", "Progress", "Content", "Completed");
        assertThat(((RunEvent.Content) events.get(2)).delta()).isEqualTo("size M");
    }

    @Test
    void agentErrorMetadataCommitsFailedAndEmitsFailedEvent() throws Exception {
        List<RunEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch finished = new CountDownLatch(1);
        AtomicInteger failCalls = new AtomicInteger();
        ConversationStore store = inMemoryStore();
        RunStore runs = new RecordingRunStore(store) {
            @Override public void fail(UUID u, UUID c, UUID r, String a, String e) { failCalls.incrementAndGet(); }
        };
        Agent agent = new Agent() {
            @Override public String name() { return "stylist"; }
            @Override public Set<String> supportedIntents() { return Set.of("outfit"); }
            @Override public AgentResponse handle(AgentRequest r) {
                return new AgentResponse("oops", AgentResponseType.TEXT, Map.of(), Map.of("error", "INVALID_INPUT"));
            }
        };
        var observer = new RecordingObserver(finished);
        var service = new ConversationService(store, runs,
                new AgentOrchestrator(List.of(agent), (r, i) -> "outfit"), observer);

        service.startStream(service.admit(UUID.randomUUID(), null, "bad", null), events::add);
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(failCalls).hasValue(1);
        assertThat(events).noneMatch(RunEvent.Completed.class::isInstance);
        assertThat(events.getLast()).isInstanceOf(RunEvent.Failed.class);
        assertThat(((RunEvent.Failed) events.getLast()).code()).isEqualTo("RUN_FAILED");
        assertThat(observer.lastOutcome).isEqualTo("FAILED");
    }

    @Test
    void persistenceFailureNeverEmitsCompleted() throws Exception {
        List<RunEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch finished = new CountDownLatch(1);
        ConversationStore store = inMemoryStore();
        RunStore runs = new RecordingRunStore(store) {
            @Override public void complete(UUID u, UUID c, UUID r, String a, String m) {
                throw new RunPersistenceException(r, c, new RuntimeException("db down"));
            }
        };
        Agent agent = new Agent() {
            @Override public String name() { return "stylist"; }
            @Override public Set<String> supportedIntents() { return Set.of("outfit"); }
            @Override public AgentResponse handle(AgentRequest r) {
                return new AgentResponse("ok", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var observer = new RecordingObserver(finished);
        var service = new ConversationService(store, runs,
                new AgentOrchestrator(List.of(agent), (r, i) -> "outfit"), observer);

        service.startStream(service.admit(UUID.randomUUID(), null, "hello", null), events::add);
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events).noneMatch(RunEvent.Completed.class::isInstance);
        assertThat(events.getLast()).isInstanceOf(RunEvent.Failed.class);
        assertThat(((RunEvent.Failed) events.getLast()).code()).isEqualTo("RUN_PERSISTENCE_UNAVAILABLE");
        assertThat(observer.lastOutcome).isEqualTo("UNRECORDED");
    }

    @Test
    void timeoutBlocksLateEventsAndHoldsSlotUntilWorkerExits() throws Exception {
        UUID user = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch allowLateExit = new CountDownLatch(1);
        CountDownLatch lateExited = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicInteger timeoutCalls = new AtomicInteger();
        AtomicInteger completeCalls = new AtomicInteger();
        List<RunEvent> events = new CopyOnWriteArrayList<>();

        ConversationStore store = inMemoryStore();
        RunStore runs = new RecordingRunStore(store) {
            @Override public void timeout(UUID u, UUID c, UUID r) { timeoutCalls.incrementAndGet(); }
            @Override public void complete(UUID u, UUID c, UUID r, String a, String m) { completeCalls.incrementAndGet(); }
        };
        Agent agent = new Agent() {
            @Override public String name() { return "slow"; }
            @Override public Set<String> supportedIntents() { return Set.of("slow"); }
            @Override public AgentResponse handle(AgentRequest r) { throw new AssertionError(); }
            @Override public AgentResponse handle(AgentRequest r, AgentStreamSink sink) {
                workerStarted.countDown();
                try {
                    allowLateExit.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    // Intentionally wait for allowLateExit to simulate a worker that finishes late.
                    try { allowLateExit.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                sink.content("late-unwanted");
                lateExited.countDown();
                return new AgentResponse("late-reply", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var service = new ConversationService(store, runs,
                new AgentOrchestrator(List.of(agent), (r, i) -> "slow"),
                new RecordingObserver(finished), Duration.ofMillis(120), 1);

        service.startStream(service.admit(user, session, "hold", null), events::add);
        assertThat(workerStarted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(timeoutCalls).hasValue(1);
        assertThat(completeCalls).hasValue(0);
        assertThat(events.getLast()).isInstanceOf(RunEvent.TimedOut.class);

        // Busy takes precedence over overload while the lingering worker is still active.
        assertThatThrownBy(() -> service.admit(user, session, "overlap", null))
                .isInstanceOf(ConversationException.class)
                .extracting(ex -> ((ConversationException) ex).reason())
                .isEqualTo(ConversationException.Reason.BUSY);
        assertThatThrownBy(() -> service.admit(user, UUID.randomUUID(), "other", null))
                .isInstanceOf(RunOverloadedException.class);

        allowLateExit.countDown();
        assertThat(lateExited.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events).noneMatch(e -> e instanceof RunEvent.Content c && c.delta().equals("late-unwanted"));
        assertThat(events).noneMatch(RunEvent.Completed.class::isInstance);
    }

    @Test
    void sinkErrorStillCompletesPersistsAndReleasesCapacity() throws Exception {
        UUID user = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        AtomicInteger completeCalls = new AtomicInteger();
        CountDownLatch finished = new CountDownLatch(1);
        CountDownLatch firstReleased = new CountDownLatch(1);
        ConversationStore store = inMemoryStore();
        RunStore runs = new RecordingRunStore(store) {
            @Override public Optional<Runnable> tryReserveExecution(UUID conversation) {
                return Optional.of(firstReleased::countDown);
            }
            @Override public void complete(UUID u, UUID c, UUID r, String a, String m) {
                completeCalls.incrementAndGet();
            }
        };
        Agent agent = new Agent() {
            @Override public String name() { return "agent"; }
            @Override public Set<String> supportedIntents() { return Set.of("ok"); }
            @Override public AgentResponse handle(AgentRequest r) {
                return new AgentResponse("saved-reply", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var observer = new RecordingObserver(finished);
        var service = new ConversationService(store, runs,
                new AgentOrchestrator(List.of(agent), (r, i) -> "ok"), observer, Duration.ofSeconds(5), 1);

        var admitted = service.admit(user, session, "hello", null);
        service.startStream(admitted, event -> { throw new IllegalStateException("client disconnected"); });
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(firstReleased.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(completeCalls).hasValue(1);
        assertThat(observer.lastOutcome).isEqualTo("COMPLETED");

        // Slot and conversation lock must be released after stream exits.
        var next = service.admit(user, session, "next", null);
        assertThat(next.sessionId()).isEqualTo(session);
        CountDownLatch nextFinished = new CountDownLatch(1);
        observer.reset(nextFinished);
        service.startStream(next, event -> { });
        assertThat(nextFinished.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void busyTakesPrecedenceOverOverloadBeforeStartingStream() throws Exception {
        UUID user = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        ConversationStore store = inMemoryStore();
        Agent agent = new Agent() {
            @Override public String name() { return "agent"; }
            @Override public Set<String> supportedIntents() { return Set.of("ok"); }
            @Override public AgentResponse handle(AgentRequest r) {
                entered.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return new AgentResponse("done", AgentResponseType.TEXT, Map.of(), Map.of());
            }
        };
        var service = new ConversationService(store, RunTestSupport.runs(store),
                new AgentOrchestrator(List.of(agent), (r, i) -> "ok"),
                new RecordingObserver(finished), Duration.ofSeconds(5), 1);

        service.startStream(service.admit(user, session, "first", null), event -> { });
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> service.admit(user, session, "same", null))
                .isInstanceOf(ConversationException.class)
                .extracting(ex -> ((ConversationException) ex).reason())
                .isEqualTo(ConversationException.Reason.BUSY);
        assertThatThrownBy(() -> service.admit(user, UUID.randomUUID(), "other", null))
                .isInstanceOf(RunOverloadedException.class);
        release.countDown();
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
    }

    private static ConversationStore inMemoryStore() {
        return new ConversationStore() {
            public void verifyAccess(UUID user, UUID session) { }
            public List<Message> begin(UUID user, UUID session, boolean create, String text, int limit) {
                return List.of(new Message(MessageRole.USER, text, null));
            }
            public void appendAssistant(UUID user, UUID session, String text) { }
        };
    }

    private static class RecordingRunStore implements RunStore {
        private final ConversationStore store;
        RecordingRunStore(ConversationStore store) { this.store = store; }
        public List<Message> begin(UUID u, UUID c, UUID r, boolean create, String m, int l) {
            return store.begin(u, c, create, m, l);
        }
        public List<Message> begin(UUID u, UUID c, UUID r, boolean create, String m, int l, UUID req, String hash) {
            return begin(u, c, r, create, m, l);
        }
        public void complete(UUID u, UUID c, UUID r, String a, String m) { store.appendAssistant(u, c, m); }
        public void fail(UUID u, UUID c, UUID r, String a, String e) { }
        public void timeout(UUID u, UUID c, UUID r) { }
        public Optional<Run> find(UUID u, UUID r) { return Optional.empty(); }
        public Optional<RequestMatch> findRequest(UUID u, UUID req) { return Optional.empty(); }
        public int interruptRunning() { return 0; }
    }

    private static final class RecordingObserver implements RunObserver {
        private volatile CountDownLatch finished;
        volatile String lastOutcome;
        final AtomicInteger firstEventCalls = new AtomicInteger();
        final AtomicInteger firstContentCalls = new AtomicInteger();

        RecordingObserver(CountDownLatch finished) { this.finished = finished; }
        void reset(CountDownLatch finished) { this.finished = finished; }
        @Override public void started(UUID run, UUID conversation) { }
        @Override public void finished(UUID run, UUID conversation, String outcome, String agent, String error, long nanos) {
            this.lastOutcome = outcome;
            finished.countDown();
        }
        @Override public void busy() { }
        @Override public void streamFirstEvent(UUID run, long latencyNanos) { firstEventCalls.incrementAndGet(); }
        @Override public void streamFirstContent(UUID run, long latencyNanos) { firstContentCalls.incrementAndGet(); }
    }
}
