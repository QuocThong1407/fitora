package vn.fitora.core;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.time.Duration;

/** Synchronous conversation slice. Active turns are coordinated within one instance. */
public final class ConversationService {
    private static final System.Logger LOG = System.getLogger(ConversationService.class.getName());
    private static final int CONTEXT_MESSAGES = 20;
    private static final int CONTEXT_CHARACTERS = 16000;
    private final ConversationStore store;
    private final RunStore runs;
    private final RunObserver observer;
    private final AgentOrchestrator orchestrator;
    private final Duration runTimeout;
    private final ConcurrentMap<UUID, Object> active = new ConcurrentHashMap<>();

    public ConversationService(ConversationStore store, RunStore runs, AgentOrchestrator orchestrator, RunObserver observer) {
        this(store, runs, orchestrator, observer, Duration.ofSeconds(60));
    }

    public ConversationService(ConversationStore store, RunStore runs, AgentOrchestrator orchestrator, RunObserver observer, Duration runTimeout) {
        this.store = Objects.requireNonNull(store);
        this.runs = Objects.requireNonNull(runs);
        this.orchestrator = Objects.requireNonNull(orchestrator);
        this.observer = Objects.requireNonNull(observer);
        this.runTimeout = Objects.requireNonNull(runTimeout);
        if (runTimeout.isNegative() || runTimeout.isZero()) throw new IllegalArgumentException("Run timeout must be positive");
    }

    public Result chat(UUID userId, UUID requestedSessionId, String message) {
        return chat(userId, requestedSessionId, message, null);
    }

    public Result chat(UUID userId, UUID requestedSessionId, String message, UUID requestId) {
        Objects.requireNonNull(userId);
        Objects.requireNonNull(message);
        boolean create = requestedSessionId == null;
        UUID sessionId = create ? UUID.randomUUID() : requestedSessionId;
        if (!create) store.verifyAccess(userId, sessionId);
        String requestHash = requestId == null ? null : requestHash(requestedSessionId, message);
        if (requestId != null) {
            var existing = runs.findRequest(userId, requestId);
            if (existing.isPresent()) throw new DuplicateRunRequestException(existing.get(), existing.get().requestHash().equals(requestHash));
        }
        Lease token = new Lease(sessionId);
        if (active.putIfAbsent(sessionId, token) != null) {
            observe(observer::busy);
            throw new ConversationException(ConversationException.Reason.BUSY);
        }
        try {
            UUID runId = UUID.randomUUID();
            List<Message> context;
            try {
                context = boundContext(runs.begin(userId, sessionId, runId, create, message, CONTEXT_MESSAGES, requestId, requestHash));
            } catch (RequestKeyConflict conflict) {
                var existing = runs.findRequest(userId, requestId).orElseThrow(() -> conflict);
                throw new DuplicateRunRequestException(existing, existing.requestHash().equals(requestHash));
            }
            long started = System.nanoTime();
            RunDeadline deadline = RunDeadline.after(runTimeout);
            observe(() -> observer.started(runId, sessionId));
            String outcome = "UNRECORDED";
            String agent = null;
            String errorCode = null;
            try {
                AgentResponse response;
                try {
                    AgentRequest request = new AgentRequest(userId, sessionId, message,
                            new ConversationContext(sessionId, userId, context), List.of(), deadline);
                    FutureTask<AgentResponse> task = new FutureTask<>(() -> orchestrator.handle(request)) {
                        @Override public void run() {
                            try { super.run(); } finally { token.workerFinished(); }
                        }
                    };
                    token.workerStarted();
                    try {
                        Thread.ofVirtual().name("fitora-run-" + runId).start(task);
                    } catch (RuntimeException | Error ex) {
                        token.workerFinished();
                        throw ex;
                    }
                    try {
                        response = task.get(deadline.remaining().toNanos(), TimeUnit.NANOSECONDS);
                        if (deadline.expired()) throw new TimeoutException();
                    } catch (TimeoutException ex) {
                        task.cancel(true);
                        throw new RunDeadlineExceededException();
                    } catch (InterruptedException ex) {
                        task.cancel(true);
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Run interrupted", ex);
                    } catch (ExecutionException ex) {
                        if (ex.getCause() instanceof RuntimeException cause) throw cause;
                        throw new IllegalStateException("Agent execution failed", ex.getCause());
                    }
                } catch (RunDeadlineExceededException ex) {
                    runs.timeout(userId, sessionId, runId);
                    outcome = "TIMED_OUT";
                    errorCode = "RUN_TIMED_OUT";
                    throw new RunTimedOutException(runId, sessionId);
                } catch (RuntimeException ex) {
                    if (deadline.expired()) {
                        runs.timeout(userId, sessionId, runId);
                        outcome = "TIMED_OUT";
                        errorCode = "RUN_TIMED_OUT";
                        throw new RunTimedOutException(runId, sessionId);
                    }
                    runs.fail(userId, sessionId, runId, null, "AGENT_FAILURE");
                    outcome = "FAILED";
                    errorCode = "AGENT_FAILURE";
                    throw new RunFailedException(runId, sessionId);
                }
                agent = String.valueOf(response.metadata().getOrDefault("agent", "unknown"));
                if (deadline.expired()) {
                    runs.timeout(userId, sessionId, runId);
                    outcome = "TIMED_OUT";
                    errorCode = "RUN_TIMED_OUT";
                    throw new RunTimedOutException(runId, sessionId);
                }
                if (response.metadata().containsKey("error")) {
                    runs.fail(userId, sessionId, runId, agent, "AGENT_FAILURE");
                    outcome = "FAILED";
                    errorCode = "AGENT_FAILURE";
                    throw new RunFailedException(runId, sessionId);
                }
                runs.complete(userId, sessionId, runId, agent, response.text());
                outcome = "COMPLETED";
                return new Result(sessionId, runId, response);
            } finally {
                String recordedOutcome = outcome;
                String recordedAgent = agent;
                String recordedError = errorCode;
                observe(() -> observer.finished(runId, sessionId, recordedOutcome, recordedAgent,
                        recordedError, System.nanoTime() - started));
            }
        } finally {
            token.ownerFinished();
        }
    }

    private final class Lease {
        private final UUID session;
        private boolean ownerDone;
        private boolean workerDone = true;
        private Lease(UUID session) { this.session = session; }
        synchronized void workerStarted() { workerDone = false; }
        synchronized void workerFinished() { workerDone = true; release(); }
        synchronized void ownerFinished() { ownerDone = true; release(); }
        private void release() { if (ownerDone && workerDone) active.remove(session, this); }
    }

    private static String requestHash(UUID session, String message) {
        try {
            String payload = (session == null ? "" : session.toString()) + "\n" + message;
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }

    private static void observe(Runnable observation) {
        try {
            observation.run();
        } catch (RuntimeException ex) {
            LOG.log(System.Logger.Level.WARNING, "Run observation failed ({0}).", ex.getClass().getSimpleName());
        }
    }

    private static List<Message> boundContext(List<Message> messages) {
        List<Message> result = new ArrayList<>();
        int remaining = CONTEXT_CHARACTERS;
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message message = messages.get(i);
            if (message.content().length() > remaining) break;
            result.add(message);
            remaining -= message.content().length();
        }
        Collections.reverse(result);
        return List.copyOf(result);
    }

    public record Result(UUID sessionId, UUID runId, AgentResponse response) { }
}
