package vn.fitora.infrastructure.conversation;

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
import vn.fitora.core.ConversationException;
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
}