package vn.fitora.infrastructure.conversation;

import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.conversation.ConversationException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class MultiInstanceRunsIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    private DataSource ds;
    private JdbcTemplate jdbc;
    private UUID owner;
    private UUID session;

    private void setUp(String dbName) {
        DataSource admin = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        new JdbcTemplate(admin).execute("CREATE DATABASE " + dbName);
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + dbName);
        ds = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        jdbc = new JdbcTemplate(ds);
        owner = UUID.randomUUID();
        session = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", owner, owner + "@example.invalid");
    }

    private JdbcConversationStore store(String instance, Duration lease) {
        return new JdbcConversationStore(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)), instance, lease);
    }

    @Test void secondInstanceIsBusyOnSameSessionAndLeavesNoOrphanMessage() {
        setUp("multi_busy");
        var a = store("a", Duration.ofMinutes(2));
        var b = store("b", Duration.ofMinutes(2));
        a.begin(owner, session, UUID.randomUUID(), true, "first", 20);
        assertThatThrownBy(() -> b.begin(owner, session, UUID.randomUUID(), false, "second", 20))
                .isInstanceOfSatisfying(ConversationException.class,
                        e -> assertThat(e.reason()).isEqualTo(ConversationException.Reason.BUSY));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=?", Integer.class, session)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.runs WHERE conversation_id=? AND status='RUNNING'", Integer.class, session)).isEqualTo(1);
    }

    @Test void expiredLeaseFreesSessionAfterInstanceDied() {
        setUp("multi_lease");
        var dead = store("dead", Duration.ofSeconds(1));
        UUID stale = UUID.randomUUID();
        dead.begin(owner, session, stale, true, "first", 20);
        jdbc.update("UPDATE agent.runs SET started_at = now() - interval '5 minutes' WHERE id=?", stale);
        var live = store("live", Duration.ofSeconds(1));
        live.begin(owner, session, UUID.randomUUID(), false, "again", 20);
        assertThat(live.find(owner, stale).orElseThrow().status()).isEqualTo("INTERRUPTED");
        assertThat(jdbc.queryForObject("SELECT error_code FROM agent.runs WHERE id=?", String.class, stale)).isEqualTo("LEASE_EXPIRED");
    }

    @Test void interruptRunningOnlyTouchesOwnInstance() {
        setUp("multi_interrupt");
        UUID otherSession = UUID.randomUUID();
        var a = store("a", Duration.ofMinutes(2));
        var b = store("b", Duration.ofMinutes(2));
        UUID runA = UUID.randomUUID(), runB = UUID.randomUUID();
        a.begin(owner, session, runA, true, "from a", 20);
        b.begin(owner, otherSession, runB, true, "from b", 20);
        assertThat(a.interruptRunning()).isEqualTo(1);
        assertThat(a.find(owner, runA).orElseThrow().status()).isEqualTo("INTERRUPTED");
        assertThat(b.find(owner, runB).orElseThrow().status()).isEqualTo("RUNNING");
    }

    @Test void replacedGenerationCannotStartOrCompleteRuns() throws Exception {
        setUp("multi_fencing");
        var oldIdentity = new InstanceIdentityGuard(ds, "fenced-instance");
        oldIdentity.acquire();
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var oldStore = new JdbcConversationStore(jdbc, tx, "fenced-instance", Duration.ofMinutes(2), 3000, 1000, oldIdentity);
        UUID oldRun = UUID.randomUUID();
        oldStore.begin(owner, session, oldRun, true, "first", 20);
        assertThat(jdbc.queryForObject("SELECT pg_terminate_backend(pid) FROM pg_locks WHERE locktype='advisory' AND granted AND database=(SELECT oid FROM pg_database WHERE datname=current_database())", Boolean.class)).isTrue();
        var newIdentity = new InstanceIdentityGuard(ds, "fenced-instance");
        newIdentity.acquire();
        try {
            assertThatThrownBy(() -> oldStore.complete(owner, session, oldRun, "agent", "stale reply"))
                    .isInstanceOf(vn.fitora.core.run.RunPersistenceException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=? AND role='ASSISTANT'", Integer.class, session)).isZero();
            assertThatThrownBy(() -> oldStore.begin(owner, UUID.randomUUID(), UUID.randomUUID(), true, "stale", 20))
                    .isInstanceOf(vn.fitora.core.run.RunPersistenceException.class);
        } finally { newIdentity.release(); }
    }

    @Test void generationTakeoverWaitsForExistingTransaction() throws Exception {
        setUp("multi_fencing_race");
        var previous = new InstanceIdentityGuard(ds, "race-instance");
        previous.acquire();
        try (var transaction = ds.getConnection(); var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            transaction.setAutoCommit(false);
            try (var statement = transaction.prepareStatement("SELECT generation FROM agent.instance_ownership WHERE instance_id=? FOR SHARE")) {
                statement.setString(1, "race-instance");
                try (var row = statement.executeQuery()) { assertThat(row.next()).isTrue(); }
            }
            previous.release();
            var entered = new java.util.concurrent.CountDownLatch(1);
            var next = new InstanceIdentityGuard(ds, "race-instance");
            var takeover = executor.submit(() -> { entered.countDown(); next.acquire(); return next.generation(); });
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> takeover.get(300, java.util.concurrent.TimeUnit.MILLISECONDS))
                    .isInstanceOf(java.util.concurrent.TimeoutException.class);
            transaction.commit();
            assertThat(takeover.get(5, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(2L);
            next.release();
        }
    }

    @Test void releasingPooledIdentitySessionFreesItsConversationReservations() throws Exception {
        setUp("multi_execution_release");
        try (var pool = new HikariDataSource()) {
            pool.setDataSource(ds);
            pool.setMaximumPoolSize(2);
            var first = new InstanceIdentityGuard(pool, "holder-a");
            var second = new InstanceIdentityGuard(pool, "holder-b");
            try {
                first.acquire();
                second.acquire();
                assertThat(first.tryReserveExecution(session)).isPresent();
                assertThat(second.tryReserveExecution(session)).isEmpty();

                first.release();

                second.tryReserveExecution(session).orElseThrow().run();
            } finally {
                second.release();
                first.release();
            }
        }
    }
}
