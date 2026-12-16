package vn.fitora.infrastructure.conversation;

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
import vn.fitora.core.conversation.Message;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class JdbcConversationStoreIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Test void slowStatementRollsBackRunAndConversation() {
        DataSource admin = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        new JdbcTemplate(admin).execute("CREATE DATABASE run_statement_timeout");
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/run_statement_timeout");
        DataSource ds = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        UUID owner = UUID.randomUUID(), session = UUID.randomUUID(), run = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?, ?, 'x')", owner, owner + "@example.invalid");
        jdbc.execute("CREATE FUNCTION agent.slow_test() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN PERFORM pg_sleep(1); RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER slow_test BEFORE INSERT ON agent.messages FOR EACH ROW EXECUTE FUNCTION agent.slow_test()");
        var store = new JdbcConversationStore(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)), 200, 100);
        assertThatThrownBy(() -> store.begin(owner, session, run, true, "hello", 20))
                .isInstanceOf(vn.fitora.core.run.RunPersistenceException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.conversations WHERE id=?", Integer.class, session)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.runs WHERE id=?", Integer.class, run)).isZero();
    }

    @Test void failureReportedAfterCommitLeavesOutcomeDiscoverable() {
        DataSource admin = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        new JdbcTemplate(admin).execute("CREATE DATABASE run_commit_unknown");
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/run_commit_unknown");
        DataSource ds = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        UUID owner = UUID.randomUUID(), session = UUID.randomUUID(), run = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?, ?, 'x')", owner, owner + "@example.invalid");
        var manager = new DataSourceTransactionManager(ds);
        var normal = new JdbcConversationStore(jdbc, new TransactionTemplate(manager));
        normal.begin(owner, session, run, true, "hello", 20);
        var simulateLostAck = new TransactionTemplate(manager) {
            @Override public <T> T execute(org.springframework.transaction.support.TransactionCallback<T> callback) {
                super.execute(callback);
                throw new org.springframework.transaction.TransactionSystemException("simulated lost commit acknowledgement");
            }
        };
        var ambiguous = new JdbcConversationStore(jdbc, simulateLostAck);
        assertThatThrownBy(() -> ambiguous.complete(owner, session, run, "agent", "answer"))
                .isInstanceOf(vn.fitora.core.run.RunPersistenceException.class);
        assertThat(normal.find(owner, run).orElseThrow().status()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=? AND role='ASSISTANT'", Integer.class, session)).isEqualTo(1);
    }

    @Test void lockedRunTimesOutAndRollsBackAssistantMessage() throws Exception {
        DataSource admin = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        new JdbcTemplate(admin).execute("CREATE DATABASE run_lock_timeout");
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/run_lock_timeout");
        DataSource ds = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        UUID owner = UUID.randomUUID(), session = UUID.randomUUID(), run = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?, ?, 'x')", owner, owner + "@example.invalid");
        var store = new JdbcConversationStore(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)), 3000, 200);
        store.begin(owner, session, run, true, "first", 20);
        try (var connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement("SELECT id FROM agent.runs WHERE id=? FOR UPDATE")) {
                statement.setObject(1, run);
                statement.executeQuery();
            }
            assertThatThrownBy(() -> store.complete(owner, session, run, "agent", "answer"))
                    .isInstanceOf(vn.fitora.core.run.RunPersistenceException.class);
            connection.rollback();
        }
        assertThat(store.find(owner, run).orElseThrow().status()).isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=?", Integer.class, session)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SHOW lock_timeout", String.class)).isEqualTo("0");
        store.complete(owner, session, run, "agent", "answer");
        assertThat(store.find(owner, run).orElseThrow().status()).isEqualTo("COMPLETED");
    }

    @Test void upgradesV10RunsAndRejectsLateCompletionAfterTimeout() {
        DataSource adminDs = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        new JdbcTemplate(adminDs).execute("CREATE DATABASE run_timeout_upgrade");
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/run_timeout_upgrade");
        DataSource old = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(old).target("10").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(old);
        UUID owner = UUID.randomUUID(), session = UUID.randomUUID(), run = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?, ?, 'x')", owner, owner + "@example.invalid");
        jdbc.update("INSERT INTO agent.conversations(id,user_id) VALUES (?,?)", session, owner);
        jdbc.update("INSERT INTO agent.runs(id,conversation_id,status) VALUES (?,?,'RUNNING')", run, session);
        Flyway.configure().dataSource(old).load().migrate();
        var store = new JdbcConversationStore(jdbc, new TransactionTemplate(new DataSourceTransactionManager(old)));
        assertThat(store.find(owner, run).orElseThrow().status()).isEqualTo("INTERRUPTED");
        UUID fresh = UUID.randomUUID();
        store.begin(owner, session, fresh, false, "again", 20);
        store.timeout(owner, session, fresh);
        assertThat(store.find(owner, fresh).orElseThrow().status()).isEqualTo("TIMED_OUT");
        assertThatThrownBy(() -> store.complete(owner, session, fresh, "agent", "late")).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=? AND role='ASSISTANT'", Integer.class, session)).isZero();
    }

    @Test void upgradesExistingMessagesInChronologicalOrder() {
        DataSource ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate admin = new JdbcTemplate(ds);
        admin.execute("CREATE DATABASE conversation_upgrade");
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/conversation_upgrade");
        DataSource old = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(old).target("6").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(old);
        UUID owner = UUID.randomUUID(), session = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?, 'upgrade@test.vn', 'x')", owner);
        jdbc.update("INSERT INTO agent.conversations(id,user_id) VALUES (?,?)", session, owner);
        jdbc.update("INSERT INTO agent.messages(conversation_id,role,content,created_at) VALUES (?, 'USER', 'later', '2026-01-02'), (?, 'USER', 'earlier', '2026-01-01')", session, session);
        Flyway.configure().dataSource(old).load().migrate();
        var store = new JdbcConversationStore(jdbc, new TransactionTemplate(new DataSourceTransactionManager(old)));
        assertThat(store.begin(owner, session, false, "new", 20)).extracting(Message::content)
                .containsExactly("earlier", "later", "new");
    }

    @Test void persistsOrderedMessagesAndEnforcesOwnershipAcrossStoreInstances() {
        DataSource ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        UUID owner = UUID.randomUUID(), stranger = UUID.randomUUID(), session = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, "owner@test.vn", stranger, "other@test.vn");
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var store = new JdbcConversationStore(jdbc, tx);
        store.begin(owner, session, true, "first", 20);
        store.appendAssistant(owner, session, "answer");
        var reopened = new JdbcConversationStore(new JdbcTemplate(ds), tx);
        assertThat(reopened.begin(owner, session, false, "follow up", 20)).extracting(Message::content)
                .containsExactly("first", "answer", "follow up");
        assertThatThrownBy(() -> reopened.verifyAccess(stranger, session)).isInstanceOf(ConversationException.class);
        assertThatThrownBy(() -> reopened.begin(stranger, session, false, "attack", 20))
                .isInstanceOf(ConversationException.class);
        assertThatThrownBy(() -> reopened.begin(UUID.randomUUID(), UUID.randomUUID(), true, "hi", 20))
                .isInstanceOf(ConversationException.class);
        UUID separate = UUID.randomUUID();
        assertThat(reopened.begin(owner, separate, true, "other conversation", 20)).extracting(Message::content)
                .containsExactly("other conversation");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages", Integer.class)).isEqualTo(4);
    }
}
