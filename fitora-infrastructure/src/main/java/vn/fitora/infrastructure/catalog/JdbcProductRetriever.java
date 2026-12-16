// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/catalog/JdbcProductRetriever.java
package vn.fitora.infrastructure.catalog;

import java.sql.Array;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.catalog.RetrievedProduct;

public class JdbcProductRetriever implements ProductRetriever {

    public static final String TEXT_TABLE = "product_embeddings";
    public static final String MULTIMODAL_TABLE = "product_embeddings_mm";
    private static final Set<String> ALLOWED_TABLES = Set.of(TEXT_TABLE, MULTIMODAL_TABLE);

    private final JdbcTemplate jdbc;
    private final String embeddingTable;

    public JdbcProductRetriever(JdbcTemplate jdbc) {
        this(jdbc, TEXT_TABLE);
    }

    public JdbcProductRetriever(JdbcTemplate jdbc, String embeddingTable) {
        if (!ALLOWED_TABLES.contains(embeddingTable)) {
            throw new IllegalArgumentException("Unsupported embedding table: " + embeddingTable);
        }
        this.jdbc = jdbc;
        this.embeddingTable = embeddingTable;
    }

    @Override
    public List<RetrievedProduct> search(float[] queryEmbedding, ProductFilter filter, int topK) {
        if (queryEmbedding == null || queryEmbedding.length != EmbeddingClient.DIMENSIONS) {
            throw new IllegalArgumentException(
                    "queryEmbedding must have " + EmbeddingClient.DIMENSIONS + " dimensions");
        }
        if (topK <= 0) {
            throw new IllegalArgumentException("topK must be positive");
        }
        ProductFilter f = filter == null ? ProductFilter.none() : filter;
        String vector = toVectorLiteral(queryEmbedding);

        StringBuilder sql = new StringBuilder("""
                SELECT p.id, p.name, p.category, p.gender, p.description, p.style_tags, p.price,
                       1 - (e.embedding <=> ?::public.vector) AS score
                FROM fashion.%s e
                JOIN fashion.products p ON p.id = e.product_id
                WHERE 1 = 1
                """.formatted(embeddingTable));
        List<Object> args = new ArrayList<>();
        args.add(vector);

        if (f.gender() != null) {
            sql.append(" AND p.gender IN (?, 'UNISEX')");
            args.add(f.gender().name());
        }
        if (f.minPrice() != null) {
            sql.append(" AND p.price >= ?");
            args.add(f.minPrice());
        }
        if (f.maxPrice() != null) {
            sql.append(" AND p.price <= ?");
            args.add(f.maxPrice());
        }
        if (!f.styleTags().isEmpty()) {
            sql.append(" AND p.style_tags && ?::text[]");
            args.add(f.styleTags().toArray(new String[0]));
        }
        sql.append(" ORDER BY e.embedding <=> ?::public.vector LIMIT ?");
        args.add(vector);
        args.add(topK);

        return jdbc.query(sql.toString(), ps -> {
            for (int i = 0; i < args.size(); i++) {
                Object arg = args.get(i);
                if (arg instanceof String[] tags) {
                    ps.setArray(i + 1, ps.getConnection().createArrayOf("text", tags));
                } else {
                    ps.setObject(i + 1, arg);
                }
            }
        }, (rs, rowNum) -> new RetrievedProduct(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("category"),
                Gender.valueOf(rs.getString("gender")),
                rs.getString("description"),
                toList(rs.getArray("style_tags")),
                rs.getBigDecimal("price").longValue(),
                rs.getDouble("score")));
    }

    private static List<String> toList(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        return List.of((String[]) array.getArray());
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