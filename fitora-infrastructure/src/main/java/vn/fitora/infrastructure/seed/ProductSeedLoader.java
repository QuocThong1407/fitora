// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/seed/ProductSeedLoader.java
package vn.fitora.infrastructure.seed;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
import vn.fitora.core.provider.EmbeddingClient;

class ProductSeedLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductSeedLoader.class);
    private static final String DEFAULT_PATTERN = "classpath*:seed/products-*.json";

    private static final String INSERT_PRODUCT = """
            INSERT INTO fashion.products
                (id, code, name, category, product_type, in_stock, description, style_tags, price, size_chart, gender)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
            ON CONFLICT (code) DO NOTHING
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
        List<SeedProduct> products = readAll();
        if (products.isEmpty()) {
            log.warn("Seed enabled but no files match {}", pattern);
            return;
        }

        List<PreparedProduct> prepared = new ArrayList<>();
        for (SeedProduct product : products) {
            String code = seedCode(product);
            rejectAmbiguousMatch(product, code);
            Boolean exists = jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM fashion.products WHERE code = ?)", Boolean.class, code);
            if (!Boolean.TRUE.equals(exists)) {
                prepared.add(new PreparedProduct(product, code, embeddings.embed(embeddingText(product))));
            }
        }

        Integer inserted = tx.execute(status -> {
            int count = 0;
            for (PreparedProduct product : prepared) {
                count += insert(product);
            }
            return count;
        });
        log.info("Seeded {} new products with embeddings", inserted);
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
                || p.productType() == null || !p.productType().matches("[a-z0-9]+(?:-[a-z0-9]+)*")
                || p.productType().length() > 40 || p.inStock() == null
                || p.gender() == null || p.price() < 0 || p.price() > Integer.MAX_VALUE) {
            throw new IllegalStateException("Invalid seed product: " + p);
        }
    }

    private static String seedCode(SeedProduct p) {
        UUID seedKey = UUID.nameUUIDFromBytes((p.category() + "\0" + p.name()).getBytes(StandardCharsets.UTF_8));
        return "SEED-" + seedKey.toString().replace("-", "").toUpperCase(java.util.Locale.ROOT);
    }

    private void rejectAmbiguousMatch(SeedProduct p, String code) {
        Boolean ambiguous = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM fashion.products
                    WHERE category = ? AND name = ? AND code IS DISTINCT FROM ?
                )
                """, Boolean.class, p.category(), p.name(), code);
        if (Boolean.TRUE.equals(ambiguous)) {
            throw new IllegalStateException("Seed product matches an existing product without the seed code; "
                    + "resolve the product mapping before seeding.");
        }
    }

    private int insert(PreparedProduct prepared) {
        SeedProduct p = prepared.product();
        String code = prepared.code();
        rejectAmbiguousMatch(p, code);
        UUID id = UUID.randomUUID();
        String sizeChart = p.sizeChart() == null || p.sizeChart().isNull()
                ? null
                : mapper.writeValueAsString(p.sizeChart());
        List<String> tags = p.styleTags() == null ? List.of() : p.styleTags();

        int inserted = jdbc.update(INSERT_PRODUCT, (PreparedStatementSetter) ps -> {
            ps.setObject(1, id);
            ps.setString(2, code);
            ps.setString(3, p.name());
            ps.setString(4, p.category());
            ps.setString(5, p.productType());
            ps.setBoolean(6, p.inStock());
            ps.setString(7, p.description());
            ps.setArray(8, ps.getConnection().createArrayOf("text", tags.toArray()));
            ps.setLong(9, p.price());
            ps.setString(10, sizeChart);
            ps.setString(11, p.gender());
        });

        if (inserted == 1) {
            jdbc.update(INSERT_EMBEDDING, id, toVectorLiteral(prepared.embedding()));
        }
        return inserted;
    }

    private record PreparedProduct(SeedProduct product, String code, float[] embedding) {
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
