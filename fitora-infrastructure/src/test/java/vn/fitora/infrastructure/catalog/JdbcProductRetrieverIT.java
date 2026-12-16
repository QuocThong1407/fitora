// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/catalog/JdbcProductRetrieverIT.java
package vn.fitora.infrastructure.catalog;

import java.util.List;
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
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.RetrievedProduct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

@Testcontainers
class JdbcProductRetrieverIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static JdbcProductRetriever retriever;

    @BeforeAll
    static void setUp() {
        DataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        // A gần nhất với vec(0), C ở giữa, B xa nhất.
        insert(jdbc, "Áo thun trắng", "Áo thun", "FEMALE", "{casual}", 200_000, vec(0));
        insert(jdbc, "Áo khoác bomber", "Áo khoác", "MALE", "{streetwear}", 600_000, vec(1));
        insert(jdbc, "Sơ mi unisex", "Áo sơ mi", "UNISEX", "{vintage,casual}", 400_000, vec(0, 1));

        retriever = new JdbcProductRetriever(jdbc);
    }

    @Test
    void ordersByCosineSimilarity() {
        List<RetrievedProduct> result = retriever.search(vec(0), ProductFilter.none(), 10);

        assertThat(result).extracting(RetrievedProduct::name)
                .containsExactly("Áo thun trắng", "Sơ mi unisex", "Áo khoác bomber");
        assertThat(result.get(0).score()).isCloseTo(1.0, within(1e-4));
        assertThat(result.get(1).score()).isCloseTo(0.7071, within(1e-3));
        assertThat(result.get(2).score()).isCloseTo(0.0, within(1e-4));
    }

    @Test
    void respectsTopK() {
        assertThat(retriever.search(vec(0), ProductFilter.none(), 2))
                .extracting(RetrievedProduct::name)
                .containsExactly("Áo thun trắng", "Sơ mi unisex");
    }

    @Test
    void genderFilterKeepsUnisex() {
        ProductFilter female = new ProductFilter(Gender.FEMALE, null, null, null);
        assertThat(retriever.search(vec(0), female, 10))
                .extracting(RetrievedProduct::name)
                .containsExactly("Áo thun trắng", "Sơ mi unisex");

        ProductFilter male = new ProductFilter(Gender.MALE, null, null, null);
        assertThat(retriever.search(vec(0), male, 10))
                .extracting(RetrievedProduct::name)
                .containsExactly("Sơ mi unisex", "Áo khoác bomber");
    }

    @Test
    void priceFilter() {
        ProductFilter cheap = new ProductFilter(null, null, 300_000L, null);
        assertThat(retriever.search(vec(0), cheap, 10))
                .extracting(RetrievedProduct::name).containsExactly("Áo thun trắng");

        ProductFilter pricey = new ProductFilter(null, 500_000L, null, null);
        assertThat(retriever.search(vec(0), pricey, 10))
                .extracting(RetrievedProduct::name).containsExactly("Áo khoác bomber");
    }

    @Test
    void styleTagsFilterMatchesAnyTag() {
        ProductFilter tags = new ProductFilter(null, null, null, List.of("streetwear", "vintage"));
        assertThat(retriever.search(vec(0), tags, 10))
                .extracting(RetrievedProduct::name)
                .containsExactly("Sơ mi unisex", "Áo khoác bomber");
    }

    @Test
    void mapsAllFields() {
        RetrievedProduct p = retriever.search(vec(0), ProductFilter.none(), 1).get(0);

        assertThat(p.id()).isNotNull();
        assertThat(p.category()).isEqualTo("Áo thun");
        assertThat(p.gender()).isEqualTo(Gender.FEMALE);
        assertThat(p.styleTags()).containsExactly("casual");
        assertThat(p.price()).isEqualTo(200_000L);
    }

    @Test
    void rejectsInvalidArguments() {
        assertThatThrownBy(() -> retriever.search(new float[3], ProductFilter.none(), 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> retriever.search(vec(0), ProductFilter.none(), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void multimodalTableIsSearchedIndependently() {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        UUID id = jdbc.queryForObject(
                "SELECT id FROM fashion.products WHERE name = 'Áo khoác bomber'", UUID.class);
        jdbc.update("INSERT INTO fashion.product_embeddings_mm (product_id, embedding) VALUES (?, ?::public.vector)",
                id, vectorLiteral(vec(5)));

        var mm = new JdbcProductRetriever(jdbc, JdbcProductRetriever.MULTIMODAL_TABLE);

        assertThat(mm.search(vec(5), ProductFilter.none(), 10))
                .extracting(RetrievedProduct::name).containsExactly("Áo khoác bomber");
        // bảng text không bị ảnh hưởng
        assertThat(retriever.search(vec(5), ProductFilter.none(), 10)).hasSize(3);
    }

    @Test
    void rejectsUnknownEmbeddingTable() {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        assertThatThrownBy(() -> new JdbcProductRetriever(jdbc, "products; DROP TABLE x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static String vectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) {
            if (i > 0)
                sb.append(',');
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }

    private static float[] vec(int... hot) {
        float[] v = new float[EmbeddingClient.DIMENSIONS];
        for (int i : hot) {
            v[i] = 1f;
        }
        return v;
    }

    private static void insert(JdbcTemplate jdbc, String name, String category, String gender,
            String tagsLiteral, long price, float[] embedding) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO fashion.products (id, name, category, gender, style_tags, price)
                VALUES (?, ?, ?, ?, ?::text[], ?)
                """, id, name, category, gender, tagsLiteral, price);

        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(embedding[i]);
        }
        sb.append(']');
        jdbc.update("INSERT INTO fashion.product_embeddings (product_id, embedding) VALUES (?, ?::public.vector)",
                id, sb.toString());
    }
}