package vn.fitora.infrastructure.conversation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import vn.fitora.core.ConversationException;
import vn.fitora.core.ConversationStore;
import vn.fitora.core.Message;
import vn.fitora.core.MessageRole;

@Component
public final class JdbcConversationStore implements ConversationStore {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public JdbcConversationStore(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    @Override
    public void verifyAccess(UUID userId, UUID sessionId) {
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM agent.conversations WHERE id = ? AND user_id = ?)",
                Boolean.class, sessionId, userId);
        if (!Boolean.TRUE.equals(exists)) throw new ConversationException(ConversationException.Reason.NOT_FOUND);
    }

    @Override
    public List<Message> begin(UUID userId, UUID sessionId, boolean create, String message, int limit) {
        return transactions.execute(status -> {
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
}
