package vn.fitora.infrastructure.conversation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import java.util.function.Supplier;
import vn.fitora.core.run.RunPersistenceException;
import vn.fitora.core.conversation.ConversationException;
import vn.fitora.core.conversation.ConversationStore;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.run.RunStore;
import vn.fitora.core.run.RequestKeyConflict;

@Component
public final class JdbcConversationStore implements ConversationStore, RunStore {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final String instanceId;
    private final Duration lease;
    private final long statementMillis;
    private final long lockMillis;
    private InstanceIdentityGuard identity;

    public JdbcConversationStore(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this(jdbc, transactions, "default", Duration.ofMinutes(2), 3000, 1000);
    }

    public JdbcConversationStore(JdbcTemplate jdbc, TransactionTemplate transactions,
            String instanceId, Duration lease) {
        this(jdbc, transactions, instanceId, lease, 3000, 1000);
    }

    public JdbcConversationStore(JdbcTemplate jdbc, TransactionTemplate transactions, long statementMillis, long lockMillis) {
        this(jdbc, transactions, "default", Duration.ofMinutes(2), statementMillis, lockMillis);
    }

    public JdbcConversationStore(JdbcTemplate jdbc, TransactionTemplate transactions,
            @Value("${fitora.instance-id:default}") String instanceId,
            @Value("${fitora.run.lease:2m}") Duration lease,
            @Value("${fitora.run.db.statement-timeout-ms:3000}") long statementMillis,
            @Value("${fitora.run.db.lock-timeout-ms:1000}") long lockMillis) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.instanceId = instanceId;
        this.lease = lease;
        if (statementMillis < 1 || lockMillis < 1) throw new IllegalArgumentException("Database timeouts must be positive");
        this.statementMillis = statementMillis;
        this.lockMillis = lockMillis;
    }

    @Autowired
    public JdbcConversationStore(JdbcTemplate jdbc, TransactionTemplate transactions,
            @Value("${fitora.instance-id:default}") String instanceId,
            @Value("${fitora.run.lease:2m}") Duration lease,
            @Value("${fitora.run.db.statement-timeout-ms:3000}") long statementMillis,
            @Value("${fitora.run.db.lock-timeout-ms:1000}") long lockMillis,
            InstanceIdentityGuard identity) {
        this(jdbc, transactions, instanceId, lease, statementMillis, lockMillis);
        this.identity = identity;
    }

    private <T> T bounded(UUID run, UUID conversation, Supplier<T> operation) {
        try {
            return transactions.execute(status -> {
                jdbc.queryForObject("SELECT set_config('statement_timeout', ?, true)", String.class, statementMillis + "ms");
                jdbc.queryForObject("SELECT set_config('lock_timeout', ?, true)", String.class, lockMillis + "ms");
                if (identity != null) {
                    if (!identity.isTrusted()) throw new RunPersistenceException(run, conversation, new IllegalStateException("Instance ownership lost"));
                    Long generation = jdbc.queryForObject("SELECT generation FROM agent.instance_ownership WHERE instance_id = ? FOR SHARE", Long.class, instanceId);
                    if (generation == null || generation.longValue() != identity.generation())
                        throw new RunPersistenceException(run, conversation, new IllegalStateException("Instance ownership lost"));
                }
                return operation.get();
            });
        } catch (DataAccessException | TransactionException ex) {
            throw new RunPersistenceException(run, conversation, ex);
        }
    }

    @Override
    public void verifyAccess(UUID userId, UUID sessionId) {
        Boolean exists = bounded(null, sessionId, () -> jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM agent.conversations WHERE id = ? AND user_id = ?)",
                Boolean.class, sessionId, userId));
        if (!Boolean.TRUE.equals(exists)) throw new ConversationException(ConversationException.Reason.NOT_FOUND);
    }

    @Override
    public Optional<Runnable> tryReserveExecution(UUID conversation) {
        return identity == null ? RunStore.super.tryReserveExecution(conversation)
                : identity.tryReserveExecution(conversation);
    }

    @Override
    public List<Message> begin(UUID userId, UUID sessionId, boolean create, String message, int limit) {
        return bounded(null, sessionId, () -> {
            if (create) {
                int created = jdbc.update("""
                        INSERT INTO agent.conversations (id, user_id)
                        SELECT ?, id FROM agent.users WHERE id = ?
                        """, sessionId, userId);
                if (created == 0) throw new ConversationException(ConversationException.Reason.USER_NOT_FOUND);
            } else {
                verifyAccess(userId, sessionId);
            }
            insert(userId, sessionId, "USER", message);
            List<Message> result = new ArrayList<>(jdbc.query("""
                    SELECT m.role, m.content, m.created_at FROM agent.messages m
                    JOIN agent.conversations c ON c.id = m.conversation_id
                    WHERE c.id = ? AND c.user_id = ? ORDER BY m.sequence_id DESC LIMIT ?
                    """, (rs, row) -> new Message(MessageRole.valueOf(rs.getString("role")),
                    rs.getString("content"), rs.getTimestamp("created_at").toInstant()), sessionId, userId, limit));
            Collections.reverse(result);
            return List.copyOf(result);
        });
    }

    @Override
    public void appendAssistant(UUID userId, UUID sessionId, String message) {
        transactions.executeWithoutResult(status -> insert(userId, sessionId, "ASSISTANT", message));
    }

    private void insert(UUID userId, UUID sessionId, String role, String content) {
        int inserted = jdbc.update("""
                INSERT INTO agent.messages (conversation_id, role, content)
                SELECT id, ?, ? FROM agent.conversations WHERE id = ? AND user_id = ?
                """, role, content, sessionId, userId);
        if (inserted == 0) throw new ConversationException(ConversationException.Reason.NOT_FOUND);
    }

    @Override
    public List<Message> begin(UUID user, UUID conversation, UUID run, boolean create, String message, int limit) {
        return begin(user, conversation, run, create, message, limit, null, null);
    }

    @Override
    public List<Message> begin(UUID user, UUID conversation, UUID run, boolean create, String message, int limit,
                               UUID requestId, String requestHash) {
        return bounded(run, conversation, () -> {
            List<Message> history = begin(user, conversation, create, message, limit);
            sweepStale(conversation);
            try {
                jdbc.update("INSERT INTO agent.runs(id, conversation_id, status, instance_id) VALUES (?, ?, 'RUNNING', ?)",
                        run, conversation, instanceId);
            } catch (DuplicateKeyException busy) {
                throw new ConversationException(ConversationException.Reason.BUSY);
            }
            if (requestId != null && jdbc.update("""
                    INSERT INTO agent.run_requests(user_id, request_id, request_hash, run_id)
                    VALUES (?, ?, ?, ?) ON CONFLICT (user_id, request_id) DO NOTHING
                    """, user, requestId, requestHash, run) == 0) throw new RequestKeyConflict();
            return history;
        });
    }

    @Override
    public void complete(UUID user, UUID conversation, UUID run, String agent, String message) {
        bounded(run, conversation, () -> {
            insert(user, conversation, "ASSISTANT", message);
            finish(user, conversation, run, "COMPLETED", agent, null);
            return null;
        });
    }

    @Override
    public void fail(UUID user, UUID conversation, UUID run, String agent, String errorCode) {
        bounded(run, conversation, () -> { finish(user, conversation, run, "FAILED", agent, errorCode); return null; });
    }

    @Override
    public void timeout(UUID user, UUID conversation, UUID run) {
        bounded(run, conversation, () -> { finish(user, conversation, run, "TIMED_OUT", null, "RUN_TIMED_OUT"); return null; });
    }

    private void finish(UUID user, UUID conversation, UUID run, String result, String agent, String errorCode) {
        int updated = jdbc.update("""
                UPDATE agent.runs r SET status=?, agent_name=?, error_code=?, finished_at=now()
                WHERE r.id=? AND r.conversation_id=? AND r.status='RUNNING'
                  AND EXISTS (SELECT 1 FROM agent.conversations c WHERE c.id=r.conversation_id AND c.user_id=?)
                """, result, agent, errorCode, run, conversation, user);
        if (updated != 1) throw new IllegalStateException("Run finalization failed");
    }

    @Override
    public Optional<Run> find(UUID user, UUID run) {
        return bounded(run, null, () -> jdbc.query("""
                SELECT r.id, r.conversation_id, r.status, r.agent_name, r.error_code, r.started_at, r.finished_at
                FROM agent.runs r JOIN agent.conversations c ON c.id=r.conversation_id
                WHERE r.id=? AND c.user_id=?
                """, (rs, n) -> {
                    var finished = rs.getTimestamp("finished_at");
                    return new Run(rs.getObject("id", UUID.class), rs.getObject("conversation_id", UUID.class),
                            rs.getString("status"), rs.getString("agent_name"), rs.getString("error_code"),
                            rs.getTimestamp("started_at").toInstant(), finished == null ? null : finished.toInstant());
                }, run, user).stream().findFirst());
    }

    @Override
    public Optional<RequestMatch> findRequest(UUID user, UUID requestId) {
        return bounded(null, null, () -> jdbc.query("""
                SELECT r.id, r.conversation_id, r.status, r.agent_name, r.error_code, r.started_at, r.finished_at, q.request_hash
                FROM agent.run_requests q JOIN agent.runs r ON r.id=q.run_id
                JOIN agent.conversations c ON c.id=r.conversation_id
                WHERE q.user_id=? AND q.request_id=? AND c.user_id=?
                """, (rs, n) -> {
                    var finished = rs.getTimestamp("finished_at");
                    Run run = new Run(rs.getObject("id", UUID.class), rs.getObject("conversation_id", UUID.class),
                            rs.getString("status"), rs.getString("agent_name"), rs.getString("error_code"),
                            rs.getTimestamp("started_at").toInstant(), finished == null ? null : finished.toInstant());
                    return new RequestMatch(run, rs.getString("request_hash"));
                }, user, requestId, user).stream().findFirst());
    }

    @Override
    public int interruptRunning() {
        return bounded(null, null, () -> jdbc.update("UPDATE agent.runs SET status='INTERRUPTED', error_code='APPLICATION_INTERRUPTED', finished_at=now() WHERE status='RUNNING' AND (instance_id = ? OR instance_id IS NULL)", instanceId));
    }

    /** Frees a conversation whose owning instance died: its RUNNING run outlived the lease. */
    private void sweepStale(UUID conversation) {
        jdbc.update("UPDATE agent.runs SET status='INTERRUPTED', error_code='LEASE_EXPIRED', finished_at=now() WHERE conversation_id=? AND status='RUNNING' AND started_at < now() - make_interval(secs => ?)",
                conversation, (double) lease.toSeconds());
    }
}
