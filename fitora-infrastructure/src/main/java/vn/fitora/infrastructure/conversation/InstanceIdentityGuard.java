package vn.fitora.infrastructure.conversation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.DependsOn;
import vn.fitora.core.run.RunPersistenceException;

/** Holds a PostgreSQL session lock for this instance until the application stops. */
@Component
@DependsOn("flywayInitializer")
public final class InstanceIdentityGuard {
    private static final int SESSION_NETWORK_TIMEOUT_MILLIS = 5000;
    private final DataSource dataSource;
    private final String instanceId;
    private Connection connection;
    private volatile long generation;
    private volatile boolean trusted;
    private volatile boolean stopping;

    public InstanceIdentityGuard(DataSource dataSource, @Value("${fitora.instance-id:default}") String instanceId) {
        this.dataSource = dataSource;
        if (instanceId == null || instanceId.isBlank() || instanceId.length() > 100 || !instanceId.equals(instanceId.trim())) {
            throw new IllegalArgumentException("Instance ID must be 1 to 100 characters with no surrounding whitespace");
        }
        this.instanceId = instanceId;
    }

    @PostConstruct
    public void acquire() throws SQLException {
        Connection candidate = dataSource.getConnection();
        boolean acquired = false;
        try (PreparedStatement statement = candidate.prepareStatement(
                "SELECT pg_try_advisory_lock(hashtextextended(?, 0))")) {
            statement.setString(1, "fitora:instance:" + instanceId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next() || !result.getBoolean(1)) {
                    throw new IllegalStateException("FITORA instance ID is already in use: " + instanceId);
                }
            }
            acquired = true;
            try (PreparedStatement claim = candidate.prepareStatement("""
                    INSERT INTO agent.instance_ownership(instance_id, generation) VALUES (?, 1)
                    ON CONFLICT (instance_id) DO UPDATE SET generation = agent.instance_ownership.generation + 1
                    RETURNING generation
                    """)) {
                claim.setString(1, instanceId);
                try (ResultSet result = claim.executeQuery()) {
                    if (!result.next()) throw new SQLException("Failed to claim instance generation");
                    generation = result.getLong(1);
                }
            }
            candidate.setNetworkTimeout(Runnable::run, SESSION_NETWORK_TIMEOUT_MILLIS);
            connection = candidate;
            trusted = true;
        } catch (SQLException | RuntimeException ex) {
            if (acquired) {
                try (PreparedStatement unlock = candidate.prepareStatement("SELECT pg_advisory_unlock(hashtextextended(?, 0))")) {
                    unlock.setString(1, "fitora:instance:" + instanceId);
                    unlock.execute();
                } catch (SQLException unlockError) { ex.addSuppressed(unlockError); }
            }
            try { candidate.close(); } catch (SQLException closeError) { ex.addSuppressed(closeError); }
            throw ex;
        }
    }

    public long generation() { return generation; }

    public boolean isTrusted() { return trusted; }

    synchronized Optional<Runnable> tryReserveExecution(UUID conversation) {
        if (!trusted) {
            throw new RunPersistenceException(null, conversation, new IllegalStateException("Instance ownership lost"));
        }
        if (!executionLock("SELECT pg_try_advisory_lock(hashtextextended(?, 0))", conversation)) {
            return Optional.empty();
        }
        return Optional.of(() -> releaseExecution(conversation));
    }

    private synchronized void releaseExecution(UUID conversation) {
        if (trusted && !executionLock("SELECT pg_advisory_unlock(hashtextextended(?, 0))", conversation)) {
            trusted = false;
            throw new RunPersistenceException(null, conversation, new IllegalStateException("Conversation lock lost"));
        }
    }

    private boolean executionLock(String sql, UUID conversation) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, "fitora:conversation:" + conversation);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) throw new SQLException("Conversation lock operation returned no result");
                return result.getBoolean(1);
            }
        } catch (SQLException ex) {
            // An I/O failure can leave the outcome of acquiring or releasing a lock unknown.
            trusted = false;
            throw new RunPersistenceException(null, conversation, ex);
        }
    }

    private synchronized boolean checkSession() throws SQLException {
        if (stopping) return true;
        if (!trusted) return false;
        try {
            trusted = connection.isValid(2);
            return trusted;
        } catch (SQLException | RuntimeException ex) {
            trusted = false;
            throw ex;
        }
    }

    /** Monitor the original session; a replacement connection cannot prove ownership. */
    public void startMonitoring(Runnable onLoss) {
        Thread.ofPlatform().daemon(true).name("fitora-identity-watchdog").start(() -> {
            while (!stopping) {
                try {
                    Thread.sleep(2000);
                    if (!checkSession()) throw new SQLException("Identity session is unavailable");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (SQLException | RuntimeException ex) {
                    if (!stopping) {
                        onLoss.run();
                    }
                    return;
                }
            }
        });
    }

    @PreDestroy
    public synchronized void release() throws SQLException {
        stopping = true;
        trusted = false;
        if (connection == null) return;
        try (Connection held = connection) {
            try (PreparedStatement statement = held.prepareStatement("SELECT pg_advisory_unlock_all()")) {
                statement.execute();
            } catch (SQLException ex) {
                // A pooled session must not go back to the pool with advisory locks attached.
                try { held.abort(Runnable::run); } catch (SQLException abortError) { ex.addSuppressed(abortError); }
                throw ex;
            }
        } finally {
            connection = null;
        }
    }
}
