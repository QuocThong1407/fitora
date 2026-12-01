// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/fit/JdbcMeasurementProviderIT.java
package vn.fitora.infrastructure.fit;

import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.fashion.fit.BodyMeasurements;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class JdbcMeasurementProviderIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static JdbcMeasurementProvider provider;
    private static UUID fullUser;
    private static UUID partialUser;
    private static UUID noProfileUser;

    @BeforeAll
    static void setUp() {
        DataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        fullUser = insertUser(jdbc, "full@test.vn");
        partialUser = insertUser(jdbc, "partial@test.vn");
        noProfileUser = insertUser(jdbc, "none@test.vn");

        jdbc.update("""
                INSERT INTO fashion.user_profiles (user_id, height_cm, weight_kg, bust_cm, waist_cm, hip_cm)
                VALUES (?, 162.5, 52.0, 84.0, 66.5, 92.0)
                """, fullUser);
        jdbc.update("""
                INSERT INTO fashion.user_profiles (user_id, height_cm, weight_kg)
                VALUES (?, 170.0, 65.0)
                """, partialUser);

        provider = new JdbcMeasurementProvider(jdbc);
    }

    @Test
    void readsAllMeasurements() {
        BodyMeasurements m = provider.find(fullUser).orElseThrow();

        assertThat(m.heightCm()).isEqualTo(162.5);
        assertThat(m.weightKg()).isEqualTo(52.0);
        assertThat(m.bustCm()).isEqualTo(84.0);
        assertThat(m.waistCm()).isEqualTo(66.5);
        assertThat(m.hipCm()).isEqualTo(92.0);
    }

    @Test
    void missingColumnsBecomeNull() {
        BodyMeasurements m = provider.find(partialUser).orElseThrow();

        assertThat(m.heightCm()).isEqualTo(170.0);
        assertThat(m.weightKg()).isEqualTo(65.0);
        assertThat(m.bustCm()).isNull();
        assertThat(m.waistCm()).isNull();
        assertThat(m.hipCm()).isNull();
    }

    @Test
    void returnsEmptyWhenNoProfileOrNullUser() {
        assertThat(provider.find(noProfileUser)).isEmpty();
        assertThat(provider.find(UUID.randomUUID())).isEmpty();
        assertThat(provider.find(null)).isEmpty();
    }

    private static UUID insertUser(JdbcTemplate jdbc, String email) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users (id, email, password_hash) VALUES (?, ?, 'x')", id, email);
        return id;
    }
}