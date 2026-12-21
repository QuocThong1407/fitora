package vn.fitora.core.run;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.IntSupplier;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentStreamSink;
import vn.fitora.core.conversation.ConversationContext;
import vn.fitora.core.conversation.ConversationException;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.execution.RunDeadline;
import vn.fitora.core.execution.RunDeadlineExceededException;

/**
 * Synchronous conversation slice. Active turns retain their reservation until
 * both the request and the worker finish.
 */
public final class ConversationService {
    private static final System.Logger LOG = System.getLogger(ConversationService.class.getName());
    private static final int CONTEXT_MESSAGES = 20;
    private static final int CONTEXT_CHARACTERS = 16000;
    private final ConversationStore store;
    private final RunStore runs;
    private final RunObserver observer;
    private final AgentOrchestrator orchestrator;
    private final Duration runTimeout;
    private final Semaphore permits;
    private final int capacity;
    private final AtomicInteger lingering = new AtomicInteger();
    private final IntSupplier occupiedMetric;
    private final IntSupplier lingeringMetric;
    private final ConcurrentMap<UUID, Lease> active = new ConcurrentHashMap<>();
    private volatile boolean accepting = true;
    private final Object admissionGate = new Object();

    public void stopAccepting() {
        synchronized (admissionGate) {
            accepting = false;
            active.values().forEach(Lease::cancelWorker);
        }
    }

    public ConversationService(ConversationStore store, RunStore runs, AgentOrchestrator orchestrator,
            RunObserver observer) {
        this(store, runs, orchestrator, observer, Duration.ofSeconds(60));
    }

    public ConversationService(ConversationStore store, RunStore runs, AgentOrchestrator orchestrator,
            RunObserver observer, Duration runTimeout) {
        this(store, runs, orchestrator, observer, runTimeout, 10);
    }

    public ConversationService(ConversationStore store, RunStore runs, AgentOrchestrator orchestrator,
            RunObserver observer, Duration runTimeout, int capacity) {
        this.store = Objects.requireNonNull(store);
        this.runs = Objects.requireNonNull(runs);
        this.orchestrator = Objects.requireNonNull(orchestrator);
        this.observer = Objects.requireNonNull(observer);
        this.runTimeout = Objects.requireNonNull(runTimeout);
        if (runTimeout.isNegative() || runTimeout.isZero())
            throw new IllegalArgumentException("Run timeout must be positive");
        if (capacity < 1)
            throw new IllegalArgumentException("Run capacity must be positive");
        this.capacity = capacity;
        this.permits = new Semaphore(capacity);
        this.occupiedMetric = () -> this.capacity - permits.availablePermits();
        this.lingeringMetric = lingering::get;
        observe(() -> observer.admissionMetrics(capacity, occupiedMetric, lingeringMetric));
    }

    public Result chat(UUID userId, UUID requestedSessionId, String message) {
        return chat(userId, requestedSessionId, message, null);
    }

    public Result chat(UUID userId, UUID requestedSessionId, String message, UUID requestId) {
        return chat(userId, requestedSessionId, message, requestId, null, null);
    }

    public Result chat(UUID userId, UUID requestedSessionId, String message, UUID requestId,
            List<float[]> attachments, String attachmentDigest) {
        List<float[]> vectors = attachments == null ? List.of() : List.copyOf(attachments);
        return chatWithAttachments(userId, requestedSessionId, message, requestId, attachmentDigest,
                deadline -> vectors);
    }

    /** The digest is available for deduplication before attachment work can start. */
    public Result chatWithAttachments(UUID userId, UUID requestedSessionId, String message, UUID requestId,
            String attachmentDigest, Function<RunDeadline, List<float[]>> loadAttachments) {
        Objects.requireNonNull(loadAttachments);
        AdmittedRun admitted = admitInternal(userId, requestedSessionId, message, requestId, attachmentDigest);
        UUID sessionId = admitted.sessionId;
        UUID runId = admitted.runId;
        List<Message> context = admitted.context;
        Lease token = admitted.token;
        long started = admitted.startedNanos;
        RunDeadline deadline = admitted.deadline;
        String outcome = "UNRECORDED";
        String agent = null;
        String errorCode = null;
        try {
            try {
                AgentResponse response;
                try {
                    FutureTask<AgentResponse> task = new FutureTask<>(() -> {
                        checkWorker(deadline);
                        var attachments = loadAttachments.apply(deadline);
                        checkWorker(deadline);
                        return orchestrator.handle(new AgentRequest(userId, sessionId, message,
                                new ConversationContext(sessionId, userId, context), attachments, deadline, runId));
                    }) {
                        @Override
                        public void run() {
                            try {
                                super.run();
                            } finally {
                                token.workerFinished();
                            }
                        }
                    };
                    startWorker(token, runId, task);
                    try {
                        response = task.get(deadline.remaining().toNanos(), TimeUnit.NANOSECONDS);
                        if (deadline.expired())
                            throw new TimeoutException();
                    } catch (TimeoutException ex) {
                        task.cancel(true);
                        throw new RunDeadlineExceededException();
                    } catch (InterruptedException ex) {
                        task.cancel(true);
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Run interrupted", ex);
                    } catch (ExecutionException ex) {
                        if (ex.getCause() instanceof RuntimeException cause)
                            throw cause;
                        throw new IllegalStateException("Agent execution failed", ex.getCause());
                    }
                } catch (RunDeadlineExceededException ex) {
                    token.timedOut();
                    runs.timeout(userId, sessionId, runId);
                    outcome = "TIMED_OUT";
                    errorCode = "RUN_TIMED_OUT";
                    throw new RunTimedOutException(runId, sessionId);
                } catch (CancellationException | InstanceUnavailableException ex) {
                    throw new InstanceUnavailableException();
                } catch (RuntimeException ex) {
                    if (deadline.expired()) {
                        token.timedOut();
                        runs.timeout(userId, sessionId, runId);
                        outcome = "TIMED_OUT";
                        errorCode = "RUN_TIMED_OUT";
                        throw new RunTimedOutException(runId, sessionId);
                    }
                    runs.fail(userId, sessionId, runId, null, "AGENT_FAILURE");
                    outcome = "FAILED";
                    errorCode = "AGENT_FAILURE";
                    throw new RunFailedException(runId, sessionId, ex);
                }
                agent = String.valueOf(response.metadata().getOrDefault("agent", "unknown"));
                if (deadline.expired()) {
                    token.timedOut();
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

    /** Admits a text turn synchronously before opening a response stream. */
    public AdmittedRun admit(UUID userId, UUID requestedSessionId, String message, UUID requestId) {
        return admitInternal(userId, requestedSessionId, message, requestId, null);
    }

    /** Executes an admitted run asynchronously, emitting ordered events and committing before completion. */
    public void startStream(AdmittedRun admitted, RunEventSink sink) {
        Objects.requireNonNull(admitted, "admitted");
        Objects.requireNonNull(sink, "sink");
        if (!admitted.consumed.compareAndSet(false, true)) {
            throw new IllegalStateException("Admitted run has already been started");
        }
        try {
            Thread.ofVirtual().name("fitora-stream-" + admitted.runId).start(() -> runStream(admitted, sink));
        } catch (RuntimeException | Error ex) {
            try {
                observe(() -> observer.finished(admitted.runId, admitted.sessionId, "UNRECORDED", null,
                        "STREAM_START_FAILED", System.nanoTime() - admitted.startedNanos));
            } finally {
                admitted.token.ownerFinished();
            }
            throw ex;
        }
    }

    private AdmittedRun admitInternal(UUID userId, UUID requestedSessionId, String message, UUID requestId,
            String attachmentDigest) {
        Objects.requireNonNull(userId);
        Objects.requireNonNull(message);
        if (!accepting) throw new InstanceUnavailableException();
        boolean create = requestedSessionId == null;
        UUID sessionId = create ? UUID.randomUUID() : requestedSessionId;
        if (!create)
            store.verifyAccess(userId, sessionId);
        String requestHash = requestId == null ? null : requestHash(requestedSessionId, message, attachmentDigest);
        if (requestId != null) {
            var existing = runs.findRequest(userId, requestId);
            if (existing.isPresent())
                throw new DuplicateRunRequestException(existing.get(),
                        existing.get().requestHash().equals(requestHash));
        }
        Lease token = new Lease(sessionId);
        synchronized (admissionGate) {
            if (!accepting) throw new InstanceUnavailableException();
            if (active.putIfAbsent(sessionId, token) != null) {
                observe(observer::busy);
                throw new ConversationException(ConversationException.Reason.BUSY);
            }
        }
        try {
            if (!accepting) throw new InstanceUnavailableException();
            var reservation = runs.tryReserveExecution(sessionId);
            if (reservation.isEmpty()) {
                observe(observer::busy);
                throw new ConversationException(ConversationException.Reason.BUSY);
            }
            token.reserved(reservation.get());
            if (!accepting) throw new InstanceUnavailableException();
            if (!permits.tryAcquire()) {
                observe(observer::overloaded);
                throw new RunOverloadedException();
            }
            token.acquired();
            UUID runId = UUID.randomUUID();
            List<Message> context;
            try {
                context = boundContext(runs.begin(userId, sessionId, runId, create, message, CONTEXT_MESSAGES,
                        requestId, requestHash));
            } catch (RequestKeyConflict conflict) {
                var existing = runs.findRequest(userId, requestId).orElseThrow(() -> conflict);
                throw new DuplicateRunRequestException(existing, existing.requestHash().equals(requestHash));
            }
            long started = System.nanoTime();
            RunDeadline deadline = RunDeadline.after(runTimeout);
            observe(() -> observer.started(runId, sessionId));
            return new AdmittedRun(userId, sessionId, runId, message, context, token, started, deadline);
        } catch (Throwable ex) {
            token.ownerFinished();
            throw ex;
        }
    }

    private void startWorker(Lease token, UUID runId, FutureTask<AgentResponse> task) {
        synchronized (admissionGate) {
            token.workerStarted(task);
            try {
                Thread.ofVirtual().name("fitora-run-" + runId).start(task);
            } catch (RuntimeException | Error ex) {
                token.workerFinished();
                throw ex;
            }
        }
    }

    private void runStream(AdmittedRun admitted, RunEventSink sink) {
        UUID userId = admitted.userId;
        UUID sessionId = admitted.sessionId;
        UUID runId = admitted.runId;
        String message = admitted.message;
        List<Message> context = admitted.context;
        Lease token = admitted.token;
        long started = admitted.startedNanos;
        RunDeadline deadline = admitted.deadline;

        Object emitLock = new Object();
        AtomicBoolean terminalEmitted = new AtomicBoolean();
        AtomicInteger contentSeq = new AtomicInteger();
        AtomicBoolean firstContentRecorded = new AtomicBoolean();

        String outcome = "UNRECORDED";
        String agent = null;
        String errorCode = null;
        try {
            try {
                emitNonTerminal(sink, emitLock, terminalEmitted, deadline, new RunEvent.Started(runId, sessionId));
                observe(() -> observer.streamFirstEvent(runId, System.nanoTime() - started));

                AgentStreamSink agentSink = new AgentStreamSink() {
                    @Override
                    public void progress(String stage, String agentName) {
                        if (stage != null && !stage.isBlank()) {
                            emitNonTerminal(sink, emitLock, terminalEmitted, deadline,
                                    new RunEvent.Progress(runId, stage, agentName == null ? "unknown" : agentName));
                        }
                    }

                    @Override
                    public void content(String delta) {
                        if (delta != null && !delta.isEmpty()) {
                            boolean emitted = emitContent(sink, emitLock, terminalEmitted, contentSeq, deadline, runId, delta);
                            if (emitted && firstContentRecorded.compareAndSet(false, true)) {
                                observe(() -> observer.streamFirstContent(runId, System.nanoTime() - started));
                            }
                        }
                    }
                };

                AgentResponse response;
                try {
                    FutureTask<AgentResponse> task = new FutureTask<>(() -> {
                        checkWorker(deadline);
                        return orchestrator.handle(new AgentRequest(userId, sessionId, message,
                                new ConversationContext(sessionId, userId, context), List.of(), deadline, runId),
                                agentSink);
                    }) {
                        @Override
                        public void run() {
                            try {
                                super.run();
                            } finally {
                                token.workerFinished();
                            }
                        }
                    };
                    startWorker(token, runId, task);
                    try {
                        response = task.get(deadline.remaining().toNanos(), TimeUnit.NANOSECONDS);
                        if (deadline.expired())
                            throw new TimeoutException();
                    } catch (TimeoutException ex) {
                        task.cancel(true);
                        throw new RunDeadlineExceededException();
                    } catch (InterruptedException ex) {
                        task.cancel(true);
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Run interrupted", ex);
                    } catch (ExecutionException ex) {
                        if (ex.getCause() instanceof RuntimeException cause)
                            throw cause;
                        throw new IllegalStateException("Agent execution failed", ex.getCause());
                    }
                } catch (RunDeadlineExceededException ex) {
                    token.timedOut();
                    var result = persistAndEmitTimeout(userId, sessionId, runId, sink, emitLock, terminalEmitted);
                    outcome = result.outcome;
                    errorCode = result.errorCode;
                    return;
                } catch (CancellationException | InstanceUnavailableException ex) {
                    errorCode = "INSTANCE_UNAVAILABLE";
                    emitTerminal(sink, emitLock, terminalEmitted, new RunEvent.Failed(runId, sessionId,
                            "INSTANCE_UNAVAILABLE", "Instance is temporarily unavailable."));
                    return;
                } catch (RuntimeException ex) {
                    if (deadline.expired()) {
                        token.timedOut();
                        var result = persistAndEmitTimeout(userId, sessionId, runId, sink, emitLock, terminalEmitted);
                        outcome = result.outcome;
                        errorCode = result.errorCode;
                        return;
                    }
                    var result = persistAndEmitFailure(userId, sessionId, runId, null, sink, emitLock, terminalEmitted);
                    outcome = result.outcome;
                    errorCode = result.errorCode;
                    return;
                }

                agent = String.valueOf(response.metadata().getOrDefault("agent", "unknown"));
                if (deadline.expired()) {
                    token.timedOut();
                    var result = persistAndEmitTimeout(userId, sessionId, runId, sink, emitLock, terminalEmitted);
                    outcome = result.outcome;
                    errorCode = result.errorCode;
                    return;
                }
                if (response.metadata().containsKey("error")) {
                    var result = persistAndEmitFailure(userId, sessionId, runId, agent, sink, emitLock, terminalEmitted);
                    outcome = result.outcome;
                    errorCode = result.errorCode;
                    return;
                }
                if (contentSeq.get() == 0 && !response.text().isEmpty()) {
                    boolean emitted = emitContent(sink, emitLock, terminalEmitted, contentSeq, deadline,
                            runId, response.text());
                    if (emitted && firstContentRecorded.compareAndSet(false, true)) {
                        observe(() -> observer.streamFirstContent(runId, System.nanoTime() - started));
                    }
                }
                try {
                    runs.complete(userId, sessionId, runId, agent, response.text());
                } catch (RunPersistenceException ex) {
                    outcome = "UNRECORDED";
                    errorCode = "RUN_PERSISTENCE_UNAVAILABLE";
                    emitPersistenceFailure(sink, emitLock, terminalEmitted, runId, sessionId);
                    return;
                }
                outcome = "COMPLETED";
                emitTerminal(sink, emitLock, terminalEmitted,
                        new RunEvent.Completed(runId, sessionId, agent, response.text(), response.data()));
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

    private record TerminalOutcome(String outcome, String errorCode) { }

    private TerminalOutcome persistAndEmitTimeout(UUID userId, UUID sessionId, UUID runId, RunEventSink sink,
            Object emitLock, AtomicBoolean terminalEmitted) {
        try {
            runs.timeout(userId, sessionId, runId);
        } catch (RunPersistenceException ex) {
            emitPersistenceFailure(sink, emitLock, terminalEmitted, runId, sessionId);
            return new TerminalOutcome("UNRECORDED", "RUN_PERSISTENCE_UNAVAILABLE");
        }
        emitTerminal(sink, emitLock, terminalEmitted,
                new RunEvent.TimedOut(runId, sessionId, "RUN_TIMED_OUT", "Run timed out; please try again later."));
        return new TerminalOutcome("TIMED_OUT", "RUN_TIMED_OUT");
    }

    private TerminalOutcome persistAndEmitFailure(UUID userId, UUID sessionId, UUID runId, String agent,
            RunEventSink sink, Object emitLock, AtomicBoolean terminalEmitted) {
        try {
            runs.fail(userId, sessionId, runId, agent, "AGENT_FAILURE");
        } catch (RunPersistenceException ex) {
            emitPersistenceFailure(sink, emitLock, terminalEmitted, runId, sessionId);
            return new TerminalOutcome("UNRECORDED", "RUN_PERSISTENCE_UNAVAILABLE");
        }
        emitTerminal(sink, emitLock, terminalEmitted,
                new RunEvent.Failed(runId, sessionId, "RUN_FAILED", "Run failed; please try again later."));
        return new TerminalOutcome("FAILED", "AGENT_FAILURE");
    }

    private void emitPersistenceFailure(RunEventSink sink, Object emitLock, AtomicBoolean terminalEmitted,
            UUID runId, UUID sessionId) {
        emitTerminal(sink, emitLock, terminalEmitted, new RunEvent.Failed(runId, sessionId,
                "RUN_PERSISTENCE_UNAVAILABLE",
                "Database operation failed; the result may be unknown. Check the run or request identifier when available."));
    }

    private static void emitNonTerminal(RunEventSink sink, Object emitLock, AtomicBoolean terminalEmitted,
            RunDeadline deadline, RunEvent event) {
        synchronized (emitLock) {
            if (terminalEmitted.get() || deadline.expired()) return;
            safeEmit(sink, event);
        }
    }

    private static boolean emitContent(RunEventSink sink, Object emitLock, AtomicBoolean terminalEmitted,
            AtomicInteger contentSeq, RunDeadline deadline, UUID runId, String delta) {
        synchronized (emitLock) {
            if (terminalEmitted.get() || deadline.expired()) return false;
            int seq = contentSeq.incrementAndGet();
            safeEmit(sink, new RunEvent.Content(runId, seq, delta));
            return true;
        }
    }

    private static void emitTerminal(RunEventSink sink, Object emitLock, AtomicBoolean terminalEmitted,
            RunEvent event) {
        synchronized (emitLock) {
            if (terminalEmitted.compareAndSet(false, true)) {
                safeEmit(sink, event);
            }
        }
    }

    private static void safeEmit(RunEventSink sink, RunEvent event) {
        try {
            sink.emit(event);
        } catch (RuntimeException ex) {
            LOG.log(System.Logger.Level.WARNING, "Stream sink failed ({0}).", ex.getClass().getSimpleName());
        }
    }

    public static final class AdmittedRun {
        final UUID userId;
        final UUID sessionId;
        final UUID runId;
        final String message;
        final List<Message> context;
        final Lease token;
        final long startedNanos;
        final RunDeadline deadline;
        final AtomicBoolean consumed = new AtomicBoolean();

        private AdmittedRun(UUID userId, UUID sessionId, UUID runId, String message, List<Message> context,
                Lease token, long startedNanos, RunDeadline deadline) {
            this.userId = userId;
            this.sessionId = sessionId;
            this.runId = runId;
            this.message = message;
            this.context = context;
            this.token = token;
            this.startedNanos = startedNanos;
            this.deadline = deadline;
        }

        public UUID runId() {
            return runId;
        }

        public UUID sessionId() {
            return sessionId;
        }
    }

    private void checkWorker(RunDeadline deadline) {
        if (!accepting || Thread.currentThread().isInterrupted()) throw new InstanceUnavailableException();
        if (deadline.expired()) throw new RunDeadlineExceededException();
    }

    private final class Lease {
        private final UUID session;
        private boolean ownerDone;
        private boolean workerDone = true;
        private boolean permitHeld;
        private boolean lingeringWorker;
        private FutureTask<?> task;
        private Runnable releaseExecution;

        private Lease(UUID session) {
            this.session = session;
        }

        synchronized void reserved(Runnable releaseExecution) {
            this.releaseExecution = releaseExecution;
        }

        synchronized void acquired() {
            permitHeld = true;
        }

        synchronized void workerStarted(FutureTask<?> task) {
            if (!accepting) throw new InstanceUnavailableException();
            this.task = task;
            workerDone = false;
        }

        synchronized void cancelWorker() {
            if (task != null) task.cancel(true);
        }

        synchronized void workerFinished() {
            workerDone = true;
            if (lingeringWorker) {
                lingering.decrementAndGet();
                lingeringWorker = false;
            }
            release();
        }

        synchronized void timedOut() {
            if (!workerDone && !lingeringWorker) {
                lingeringWorker = true;
                lingering.incrementAndGet();
            }
        }

        synchronized void ownerFinished() {
            ownerDone = true;
            release();
        }

        private void release() {
            if (ownerDone && workerDone) {
                Runnable release = releaseExecution;
                releaseExecution = null;
                boolean interrupted = Thread.interrupted();
                try {
                    if (release != null) release.run();
                } catch (RunPersistenceException ex) {
                    LOG.log(System.Logger.Level.WARNING, "Could not release conversation execution for {0}.", session);
                } finally {
                    if (permitHeld) {
                        permitHeld = false;
                        permits.release();
                    }
                    active.remove(session, this);
                    if (interrupted) Thread.currentThread().interrupt();
                }
            }
        }
    }

    private static String requestHash(UUID session, String message, String attachmentDigest) {
        try {
            String payload = (session == null ? "" : session.toString()) + "\n" + message
                    + (attachmentDigest == null ? "" : "\n" + attachmentDigest);
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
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
            if (message.content().length() > remaining)
                break;
            result.add(message);
            remaining -= message.content().length();
        }
        Collections.reverse(result);
        return List.copyOf(result);
    }

    public record Result(UUID sessionId, UUID runId, AgentResponse response) {
    }
}
