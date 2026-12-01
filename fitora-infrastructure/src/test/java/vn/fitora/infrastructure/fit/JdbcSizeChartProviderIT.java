// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/fit/JdbcSizeChartProviderIT.java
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
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.fashion.fit.ProductSizeChart;
import vn.fitora.fashion.fit.SizeEntry;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class JdbcSizeChartProviderIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static JdbcSizeChartProvider provider;
    private static UUID shirtId;
    private static UUID jeansId;
    private static UUID skirtId;
    private static UUID brokenId;

    @BeforeAll
    static void setUp() {
        DataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        shirtId = insert(jdbc, "Áo sơ mi test", "Áo sơ mi", """
                {"unit":"cm","sizes":[
                 {"size":"M","bust":92,"waist":76,"hip":94,"length":72,"height_cm":[165,170],"weight_kg":[58,65]},
                 {"size":"L","bust":96,"waist":80,"hip":98,"length":74,"height_cm":[168,174],"weight_kg":[63,70]}]}
                """);
        jeansId = insert(jdbc, "Quần jeans test", "Quần jeans", """
                {"unit":"cm","sizes":[
                 {"size":"30","waist":77,"hip":94,"inseam":74,"length":98,"height_cm":[165,171],"weight_kg":[58,65]}]}
                """);
        skirtId = insert(jdbc, "Chân váy test", "Chân váy", """
                {"unit":"cm","sizes":[
                 {"size":"S","waist":64,"hip":88,"length":56,"height_cm":[150,157],"weight_kg":[42,48]}]}
                """);
        brokenId = insert(jdbc, "Chart hỏng", "Áo thun", "{\"unit\":\"cm\",\"sizes\":[]}");

        provider = new JdbcSizeChartProvider(jdbc, JsonMapper.builder().build());
    }

    @Test
    void parsesShirtChart() {
        ProductSizeChart chart = provider.find(shirtId).orElseThrow();

        assertThat(chart.productName()).isEqualTo("Áo sơ mi test");
        assertThat(chart.category()).isEqualTo("Áo sơ mi");
        assertThat(chart.sizes()).extracting(SizeEntry::size).containsExactly("M", "L");

        SizeEntry m = chart.sizes().get(0);
        assertThat(m.bust()).isEqualTo(92.0);
        assertThat(m.waist()).isEqualTo(76.0);
        assertThat(m.hip()).isEqualTo(94.0);
        assertThat(m.length()).isEqualTo(72.0);
        assertThat(m.inseam()).isNull();
        assertThat(m.heightCm().min()).isEqualTo(165.0);
        assertThat(m.heightCm().max()).isEqualTo(170.0);
        assertThat(m.weightKg().contains(60)).isTrue();
        assertThat(m.weightKg().contains(70)).isFalse();
    }

    @Test
    void jeansHaveInseamAndNoBust() {
        SizeEntry e = provider.find(jeansId).orElseThrow().sizes().get(0);

        assertThat(e.inseam()).isEqualTo(74.0);
        assertThat(e.bust()).isNull();
    }

    @Test
    void skirtHasNoBustAndNoInseam() {
        SizeEntry e = provider.find(skirtId).orElseThrow().sizes().get(0);

        assertThat(e.bust()).isNull();
        assertThat(e.inseam()).isNull();
        assertThat(e.waist()).isEqualTo(64.0);
    }

    @Test
    void returnsEmptyForUnknownNullOrEmptyChart() {
        assertThat(provider.find(UUID.randomUUID())).isEmpty();
        assertThat(provider.find(null)).isEmpty();
        assertThat(provider.find(brokenId)).isEmpty();
    }

    private static UUID insert(JdbcTemplate jdbc, String name, String category, String sizeChartJson) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO fashion.products (id, name, category, gender, style_tags, price, size_chart)
                VALUES (?, ?, ?, 'UNISEX', '{casual}'::text[], 100000, ?::jsonb)
                """, id, name, category, sizeChartJson);
        return id;
    }
}