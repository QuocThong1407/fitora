package vn.fitora.infrastructure.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import vn.fitora.core.auth.AuthStore;

@Component
public final class JdbcAuthStore implements AuthStore {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public JdbcAuthStore(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    @Override
    public boolean register(Account account, UUID sessionId, String tokenHash, Instant expiresAt) {
        return Boolean.TRUE.equals(transactions.execute(status -> {
            int count = jdbc.update("""
                    INSERT INTO agent.users (id, email, password_hash, display_name)
                    VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
                    """, account.id(), account.email(), account.passwordHash(), account.displayName());
            if (count == 0) return false;
            createSession(sessionId, account.id(), tokenHash, expiresAt);
            return true;
        }));
    }

    @Override
    public Optional<Account> findByEmail(String email) {
        return jdbc.query("SELECT id, email, password_hash, display_name FROM agent.users WHERE lower(email) = ?",
                (rs, row) -> new Account(rs.getObject("id", UUID.class), rs.getString("email"),
                        rs.getString("password_hash"), rs.getString("display_name")), email).stream().findFirst();
    }

    @Override
    public void createSession(UUID sessionId, UUID userId, String tokenHash, Instant expiresAt) {
        jdbc.update("INSERT INTO agent.auth_sessions(id,user_id,refresh_token_hash,expires_at) VALUES (?,?,?,?)",
                sessionId, userId, tokenHash, Timestamp.from(expiresAt));
    }

    @Override
    public Optional<Session> rotate(String oldHash, String newHash) {
        return jdbc.query("""
                UPDATE agent.auth_sessions SET refresh_token_hash = ?
                WHERE refresh_token_hash = ? AND expires_at > now()
                RETURNING id, user_id, expires_at
                """, (rs, row) -> new Session(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                rs.getTimestamp("expires_at").toInstant()), newHash, oldHash).stream().findFirst();
    }

    @Override
    public void revokeByHash(String tokenHash) {
        jdbc.update("DELETE FROM agent.auth_sessions WHERE refresh_token_hash = ?", tokenHash);
    }

    @Override
    public boolean active(UUID sessionId, UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM agent.auth_sessions WHERE id = ? AND user_id = ? AND expires_at > now())
                """, Boolean.class, sessionId, userId));
    }
}
