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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.IntSupplier;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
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
        Objects.requireNonNull(userId);
        Objects.requireNonNull(message);
        Objects.requireNonNull(loadAttachments);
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
            String outcome = "UNRECORDED";
            String agent = null;
            String errorCode = null;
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
                    synchronized (admissionGate) {
                        token.workerStarted(task);
                        try {
                            Thread.ofVirtual().name("fitora-run-" + runId).start(task);
                        } catch (RuntimeException | Error ex) {
                            token.workerFinished();
                            throw ex;
                        }
                    }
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
