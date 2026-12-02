package vn.fitora.core.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations required by authentication. Refresh tokens are stored only as hashes. */
public interface AuthStore {
    record Account(UUID id, String email, String passwordHash, String displayName) { }
    record Session(UUID id, UUID userId, Instant expiresAt) { }

    boolean register(Account account, UUID sessionId, String tokenHash, Instant expiresAt);
    Optional<Account> findByEmail(String email);
    void createSession(UUID sessionId, UUID userId, String tokenHash, Instant expiresAt);
    Optional<Session> rotate(String oldHash, String newHash);
    void revokeByHash(String tokenHash);
    boolean active(UUID sessionId, UUID userId);
}
