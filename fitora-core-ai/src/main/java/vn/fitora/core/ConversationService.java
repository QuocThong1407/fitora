package vn.fitora.core;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Synchronous conversation slice. Active turns are coordinated within one instance. */
public final class ConversationService {
    private static final int CONTEXT_MESSAGES = 20;
    private static final int CONTEXT_CHARACTERS = 16000;
    private final ConversationStore store;
    private final AgentOrchestrator orchestrator;
    private final ConcurrentMap<UUID, Object> active = new ConcurrentHashMap<>();

    public ConversationService(ConversationStore store, AgentOrchestrator orchestrator) {
        this.store = Objects.requireNonNull(store);
        this.orchestrator = Objects.requireNonNull(orchestrator);
    }

    public Result chat(UUID userId, UUID requestedSessionId, String message) {
        Objects.requireNonNull(userId);
        Objects.requireNonNull(message);
        boolean create = requestedSessionId == null;
        UUID sessionId = create ? UUID.randomUUID() : requestedSessionId;
        if (!create) store.verifyAccess(userId, sessionId);
        Object token = new Object();
        if (active.putIfAbsent(sessionId, token) != null)
            throw new ConversationException(ConversationException.Reason.BUSY);
        try {
            List<Message> context = boundContext(store.begin(userId, sessionId, create, message, CONTEXT_MESSAGES));
            AgentResponse response = orchestrator.handle(new AgentRequest(userId, sessionId, message,
                    new ConversationContext(sessionId, userId, context), List.of()));
            store.appendAssistant(userId, sessionId, response.text());
            return new Result(sessionId, response);
        } finally {
            active.remove(sessionId, token);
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

    public record Result(UUID sessionId, AgentResponse response) { }
}
