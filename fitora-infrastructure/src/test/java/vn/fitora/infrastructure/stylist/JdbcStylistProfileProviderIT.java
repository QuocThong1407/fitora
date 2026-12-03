// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/stylist/JdbcStylistProfileProviderIT.java
package vn.fitora.infrastructure.stylist;

import static org.assertj.core.api.Assertions.assertThat;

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
import vn.fitora.fashion.catalog.Gender;

@Testcontainers
class JdbcStylistProfileProviderIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static JdbcStylistProfileProvider provider;
    private static UUID profileUser;
    private static UUID noProfileUser;
    private static UUID noGenderUser;

    @BeforeAll
    static void setUp() {
        DataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        profileUser = insertUser(jdbc, "profile@test.vn");
        noProfileUser = insertUser(jdbc, "noprofile@test.vn");
        jdbc.update("""
                INSERT INTO fashion.user_profiles (user_id, gender, style_preference, height_cm, waist_cm)
                VALUES (?, 'MALE', 'casual', 170.0, 76.5)
                """, profileUser);

        noGenderUser = insertUser(jdbc, "nogender@test.vn");
        jdbc.update("INSERT INTO fashion.user_profiles (user_id) VALUES (?)", noGenderUser);
        provider = new JdbcStylistProfileProvider(jdbc);
    }

    @Test
    void describesStoredProfile() {
        assertThat(provider.describe(profileUser)).isEqualTo(
                "Giới tính: Nam\nPhong cách yêu thích: casual\nChiều cao: 170 cm\nVòng eo: 76.5 cm");
    }

    @Test
    void returnsNullWithoutProfile() {
        assertThat(provider.describe(noProfileUser)).isNull();
        assertThat(provider.describe(null)).isNull();
    }

    @Test
    void readsGender() {
        assertThat(provider.gender(profileUser)).isEqualTo(Gender.MALE);
        assertThat(provider.gender(noGenderUser)).isNull();
        assertThat(provider.gender(noProfileUser)).isNull();
        assertThat(provider.gender(null)).isNull();
    }

    private static UUID insertUser(JdbcTemplate jdbc, String email) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users (id, email, password_hash) VALUES (?, ?, 'x')", id, email);
        return id;
    }
}