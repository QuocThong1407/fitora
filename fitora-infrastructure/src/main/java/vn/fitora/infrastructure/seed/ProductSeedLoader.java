// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/seed/ProductSeedLoader.java
package vn.fitora.infrastructure.seed;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.core.EmbeddingClient;

class ProductSeedLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductSeedLoader.class);
    private static final String DEFAULT_PATTERN = "classpath*:seed/products-*.json";

    private static final String INSERT_PRODUCT = """
            INSERT INTO fashion.products
                (id, name, category, description, style_tags, price, size_chart, gender)
            VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
            """;
    private static final String INSERT_EMBEDDING = """
            INSERT INTO fashion.product_embeddings (product_id, embedding)
            VALUES (?, ?::public.vector)
            """;

    private final JdbcTemplate jdbc;
    private final EmbeddingClient embeddings;
    private final TransactionTemplate tx;
    private final JsonMapper mapper = JsonMapper.builder().build();

    private final String pattern;

    ProductSeedLoader(JdbcTemplate jdbc, EmbeddingClient embeddings, TransactionTemplate tx) {
        this(jdbc, embeddings, tx, DEFAULT_PATTERN);
    }

    ProductSeedLoader(JdbcTemplate jdbc, EmbeddingClient embeddings, TransactionTemplate tx, String pattern) {
        this.jdbc = jdbc;
        this.embeddings = embeddings;
        this.tx = tx;
        this.pattern = pattern;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Integer existing = jdbc.queryForObject("SELECT count(*) FROM fashion.products", Integer.class);
        if (existing != null && existing > 0) {
            log.info("Seed skipped: fashion.products already has {} rows", existing);
            return;
        }

        List<SeedProduct> products = readAll();
        if (products.isEmpty()) {
            log.warn("Seed enabled but no files match {}", pattern);
            return;
        }

        tx.executeWithoutResult(status -> products.forEach(this::insert));
        log.info("Seeded {} products with embeddings", products.size());
    }

    private List<SeedProduct> readAll() throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources(pattern);
        List<Resource> sorted = new ArrayList<>(List.of(files));
        sorted.sort(Comparator.comparing(Resource::getFilename));

        List<SeedProduct> all = new ArrayList<>();
        for (Resource file : sorted) {
            try (InputStream in = file.getInputStream()) {
                List<SeedProduct> batch = mapper.readValue(in, new TypeReference<List<SeedProduct>>() {
                });
                log.info("Read {} products from {}", batch.size(), file.getFilename());
                all.addAll(batch);
            }
        }
        all.forEach(ProductSeedLoader::validate);
        return all;
    }

    private static void validate(SeedProduct p) {
        if (p.name() == null || p.name().isBlank()
                || p.category() == null || p.category().isBlank()
                || p.gender() == null || p.price() < 0) {
            throw new IllegalStateException("Invalid seed product: " + p);
        }
    }

    private void insert(SeedProduct p) {
        UUID id = UUID.randomUUID();
        String sizeChart = p.sizeChart() == null || p.sizeChart().isNull()
                ? null
                : mapper.writeValueAsString(p.sizeChart());
        List<String> tags = p.styleTags() == null ? List.of() : p.styleTags();

        jdbc.update(INSERT_PRODUCT, (PreparedStatementSetter) ps -> {
            ps.setObject(1, id);
            ps.setString(2, p.name());
            ps.setString(3, p.category());
            ps.setString(4, p.description());
            ps.setArray(5, ps.getConnection().createArrayOf("text", tags.toArray()));
            ps.setLong(6, p.price());
            ps.setString(7, sizeChart);
            ps.setString(8, p.gender());
        });

        jdbc.update(INSERT_EMBEDDING, id, toVectorLiteral(embeddings.embed(embeddingText(p))));
    }

    private static String embeddingText(SeedProduct p) {
        String tags = p.styleTags() == null ? "" : String.join(", ", p.styleTags());
        return p.name() + ". " + p.category() + ". " + tags + ". "
                + (p.description() == null ? "" : p.description());
    }

    private static String toVectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(Float.toString(v[i]));
        }
        return sb.append(']').toString();
    }
}