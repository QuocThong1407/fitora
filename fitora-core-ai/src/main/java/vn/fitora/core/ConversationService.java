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

/** Synchronous conversation slice. Active turns are coordinated within one instance. */
public final class ConversationService {
    private static final System.Logger LOG = System.getLogger(ConversationService.class.getName());
    private static final int CONTEXT_MESSAGES = 20;
    private static final int CONTEXT_CHARACTERS = 16000;
    private final ConversationStore store;
    private final RunStore runs;
    private final RunObserver observer;
    private final AgentOrchestrator orchestrator;
    private final ConcurrentMap<UUID, Object> active = new ConcurrentHashMap<>();

    public ConversationService(ConversationStore store, RunStore runs, AgentOrchestrator orchestrator, RunObserver observer) {
        this.store = Objects.requireNonNull(store);
        this.runs = Objects.requireNonNull(runs);
        this.orchestrator = Objects.requireNonNull(orchestrator);
        this.observer = Objects.requireNonNull(observer);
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
        Object token = new Object();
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
            observe(() -> observer.started(runId, sessionId));
            String outcome = "UNRECORDED";
            String agent = null;
            String errorCode = null;
            try {
                AgentResponse response;
                try {
                    response = orchestrator.handle(new AgentRequest(userId, sessionId, message,
                            new ConversationContext(sessionId, userId, context), List.of()));
                } catch (RuntimeException ex) {
                    runs.fail(userId, sessionId, runId, null, "AGENT_FAILURE");
                    outcome = "FAILED";
                    errorCode = "AGENT_FAILURE";
                    throw new RunFailedException(runId, sessionId);
                }
                agent = String.valueOf(response.metadata().getOrDefault("agent", "unknown"));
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
            active.remove(sessionId, token);
        }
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
