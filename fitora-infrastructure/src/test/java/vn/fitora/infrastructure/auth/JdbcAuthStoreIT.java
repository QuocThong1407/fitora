package vn.fitora.infrastructure.auth;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class JdbcAuthStoreIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Test void rotatesOnlyOnceAndRevokesOneSession() {
        DataSource ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        var jdbc = new JdbcTemplate(ds);
        UUID user = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'hash')", user, "auth@example.invalid");
        var store = new JdbcAuthStore(jdbc, new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds)));
        Instant expiry = Instant.now().plusSeconds(3600);
        store.createSession(first, user, "hash-one", expiry);
        store.createSession(second, user, "hash-two", expiry);
        assertThat(store.rotate("hash-one", "hash-new")).isPresent();
        assertThat(store.rotate("hash-one", "other")).isEmpty();
        assertThat(store.active(first, user)).isTrue();
        store.revokeByHash("hash-new");
        assertThat(store.active(first, user)).isFalse();
        assertThat(store.active(second, user)).isTrue();
        assertThat(store.rotate("hash-new", "unused")).isEmpty();
    }

    @Test void concurrentRefreshCanOnlySucceedOnce() throws Exception {
        DataSource ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        var jdbc = new JdbcTemplate(ds);
        UUID user = UUID.randomUUID(), session = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'hash')", user, "race@example.invalid");
        var store = new JdbcAuthStore(jdbc, new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds)));
        store.createSession(session, user, "race-hash", Instant.now().plusSeconds(3600));
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> { start.await(); return store.rotate("race-hash", "replacement-a"); });
            var b = executor.submit(() -> { start.await(); return store.rotate("race-hash", "replacement-b"); });
            start.countDown();
            assertThat((a.get(5, TimeUnit.SECONDS).isPresent() ? 1 : 0)
                    + (b.get(5, TimeUnit.SECONDS).isPresent() ? 1 : 0)).isEqualTo(1);
        }
    }

    @Test void migrationPreservesUsersAndRejectsConflictingEmailHistory() {
        DataSource ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var admin = new JdbcTemplate(ds);
        admin.execute("CREATE DATABASE auth_upgrade");
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/auth_upgrade");
        DataSource old = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(old).target("7").load().migrate();
        var jdbc = new JdbcTemplate(old);
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?, 'User@example.invalid', 'original')", UUID.randomUUID());
        Flyway.configure().dataSource(old).load().migrate();
        assertThat(jdbc.queryForObject("SELECT password_hash FROM agent.users", String.class)).isEqualTo("original");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO agent.users(id,email,password_hash) VALUES (?, 'user@example.invalid', 'other')", UUID.randomUUID()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
