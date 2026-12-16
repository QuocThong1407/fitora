package vn.fitora.infrastructure.conversation;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import vn.fitora.core.conversation.ConversationException;
import vn.fitora.core.conversation.ConversationHistoryStore;

@Component
public final class JdbcConversationHistoryStore implements ConversationHistoryStore {
    private final JdbcTemplate jdbc;
    public JdbcConversationHistoryStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public List<Conversation> conversations(UUID userId, ConversationPosition before, int limit) {
        String condition = before == null ? "" : " AND (coalesce(last.created_at, c.created_at), c.id) < (?, ?)";
        String sql = """
                SELECT c.id, c.title, c.created_at, last.created_at AS last_at,
                       left(last.content, 160) AS preview
                FROM agent.conversations c
                LEFT JOIN LATERAL (
                    SELECT m.created_at, m.content FROM agent.messages m
                    WHERE m.conversation_id = c.id AND m.role IN ('USER', 'ASSISTANT')
                    ORDER BY m.sequence_id DESC LIMIT 1
                ) last ON true
                WHERE c.user_id = ?
                """ + condition + " ORDER BY coalesce(last.created_at, c.created_at) DESC, c.id DESC LIMIT ?";
        Object[] args = before == null ? new Object[] { userId, limit }
                : new Object[] { userId, Timestamp.from(before.activity()), before.id(), limit };
        return jdbc.query(sql, (rs, n) -> {
            Timestamp last = rs.getTimestamp("last_at");
            return new Conversation(rs.getObject("id", UUID.class), rs.getString("title"),
                    rs.getTimestamp("created_at").toInstant(), last == null ? null : last.toInstant(), rs.getString("preview"));
        }, args);
    }

    @Override
    public List<HistoryMessage> messages(UUID userId, UUID conversationId, Long before, int limit) {
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM agent.conversations WHERE id=? AND user_id=?)",
                Boolean.class, conversationId, userId);
        if (!Boolean.TRUE.equals(exists)) throw new ConversationException(ConversationException.Reason.NOT_FOUND);
        String condition = before == null ? "" : " AND m.sequence_id < ?";
        String sql = """
                SELECT m.id, m.role, m.content, m.created_at, m.sequence_id
                FROM agent.messages m JOIN agent.conversations c ON c.id=m.conversation_id
                WHERE c.id=? AND c.user_id=? AND m.role IN ('USER', 'ASSISTANT')
                """ + condition + " ORDER BY m.sequence_id DESC LIMIT ?";
        Object[] args = before == null ? new Object[] {conversationId, userId, limit}
                : new Object[] {conversationId, userId, before, limit};
        return jdbc.query(sql, (rs, n) -> new HistoryMessage(rs.getObject("id", UUID.class), rs.getString("role"),
                rs.getString("content"), rs.getTimestamp("created_at").toInstant(), rs.getLong("sequence_id")), args);
    }
}
