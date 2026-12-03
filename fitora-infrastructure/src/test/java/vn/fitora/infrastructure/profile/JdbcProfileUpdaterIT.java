// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/profile/JdbcProfileUpdaterIT.java
package vn.fitora.infrastructure.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import vn.fitora.fashion.profile.ProfilePatch;
import vn.fitora.fashion.profile.ProfileUpdater;
import vn.fitora.fashion.profile.ProfileUpdater.ProfileView;

@Testcontainers
class JdbcProfileUpdaterIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static JdbcTemplate jdbc;
    private static JdbcProfileUpdater updater;

    @BeforeAll
    static void setUp() {
        DataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(ds);
        updater = new JdbcProfileUpdater(jdbc);
    }

    @Test
    void createsProfileRowWhenMissing() {
        UUID user = insertUser("create@test.vn");

        ProfileView view = updater.update(user, new ProfilePatch(true, Gender.FEMALE, true, "casual"));

        assertThat(view.gender()).isEqualTo(Gender.FEMALE);
        assertThat(view.stylePreference()).isEqualTo("casual");
    }

    @Test
    void omittedFieldIsKept() {
        UUID user = insertUser("keep@test.vn");
        updater.update(user, new ProfilePatch(true, Gender.MALE, true, "street"));

        ProfileView view = updater.update(user, new ProfilePatch(false, null, true, "formal"));

        assertThat(view.gender()).isEqualTo(Gender.MALE);
        assertThat(view.stylePreference()).isEqualTo("formal");
    }

    @Test
    void nullClearsOnlyThatField() {
        UUID user = insertUser("clear@test.vn");
        updater.update(user, new ProfilePatch(true, Gender.FEMALE, true, "casual"));

        ProfileView view = updater.update(user, new ProfilePatch(false, null, true, null));

        assertThat(view.gender()).isEqualTo(Gender.FEMALE);
        assertThat(view.stylePreference()).isNull();
    }

    @Test
    void measurementsAreNotTouched() {
        UUID user = insertUser("measure@test.vn");
        jdbc.update("INSERT INTO fashion.user_profiles (user_id, height_cm, waist_cm) VALUES (?, 165.0, 68.0)", user);

        updater.update(user, new ProfilePatch(true, Gender.FEMALE, false, null));

        assertThat(jdbc.queryForObject(
                "SELECT height_cm FROM fashion.user_profiles WHERE user_id = ?", Double.class, user))
                .isEqualTo(165.0);
        assertThat(jdbc.queryForObject(
                "SELECT waist_cm FROM fashion.user_profiles WHERE user_id = ?", Double.class, user))
                .isEqualTo(68.0);
    }

    @Test
    void unknownUserThrows() {
        assertThatThrownBy(() -> updater.update(UUID.randomUUID(), new ProfilePatch(true, Gender.MALE, false, null)))
                .isInstanceOf(ProfileUpdater.ProfileUserNotFoundException.class);
    }

    private static UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users (id, email, password_hash) VALUES (?, ?, 'x')", id, email);
        return id;
    }
}