package vn.fitora.infrastructure.conversation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.sql.DataSource;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.DependsOn;

/** Holds a PostgreSQL session lock for this instance until the application stops. */
@Component
@DependsOn("flywayInitializer")
public final class InstanceIdentityGuard {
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

    /** Monitor the original session; a replacement connection cannot prove ownership. */
    public void startMonitoring(Runnable onLoss) {
        Thread.ofPlatform().daemon(true).name("fitora-identity-watchdog").start(() -> {
            while (!stopping) {
                try {
                    Thread.sleep(2000);
                    if (stopping) return;
                    if (!connection.isValid(2)) throw new SQLException("Identity session is unavailable");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (SQLException | RuntimeException ex) {
                    if (!stopping) {
                        trusted = false;
                        onLoss.run();
                    }
                    return;
                }
            }
        });
    }

    @PreDestroy
    public void release() throws SQLException {
        stopping = true;
        trusted = false;
        if (connection == null) return;
        try (Connection held = connection;
             PreparedStatement statement = held.prepareStatement("SELECT pg_advisory_unlock(hashtextextended(?, 0))")) {
            statement.setString(1, "fitora:instance:" + instanceId);
            statement.execute();
        } finally {
            connection = null;
        }
    }
}
