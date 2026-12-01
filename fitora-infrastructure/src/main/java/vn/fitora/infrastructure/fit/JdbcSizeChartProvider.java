// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/fit/JdbcSizeChartProvider.java
package vn.fitora.infrastructure.fit;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.fashion.fit.ProductSizeChart;
import vn.fitora.fashion.fit.Range;
import vn.fitora.fashion.fit.SizeChartProvider;
import vn.fitora.fashion.fit.SizeEntry;

/** Chỉ đọc fashion.products.size_chart (JSONB). */
public class JdbcSizeChartProvider implements SizeChartProvider {

    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;

    public JdbcSizeChartProvider(JdbcTemplate jdbc, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public Optional<ProductSizeChart> find(UUID productId) {
        if (productId == null) {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT id, name, category, size_chart::text AS size_chart
                FROM fashion.products
                WHERE id = ?
                """,
                (rs, rowNum) -> parse(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("category"),
                        rs.getString("size_chart")),
                productId).stream().flatMap(Optional::stream).findFirst();
    }

    private Optional<ProductSizeChart> parse(UUID id, String name, String category, String json) {
        if (json == null) {
            return Optional.empty();
        }
        try {
            JsonNode sizes = mapper.readTree(json).path("sizes");
            if (!sizes.isArray() || sizes.size() == 0) {
                return Optional.empty();
            }
            List<SizeEntry> entries = new ArrayList<>();
            for (JsonNode s : sizes) {
                entries.add(new SizeEntry(
                        s.path("size").asString(),
                        number(s.path("bust")),
                        number(s.path("waist")),
                        number(s.path("hip")),
                        number(s.path("length")),
                        number(s.path("inseam")),
                        range(s.path("height_cm")),
                        range(s.path("weight_kg"))));
            }
            return Optional.of(new ProductSizeChart(id, name, category, List.copyOf(entries)));
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    private static Double number(JsonNode node) {
        return node.isNumber() ? node.asDouble() : null;
    }

    private static Range range(JsonNode node) {
        if (node.isArray() && node.size() == 2 && node.get(0).isNumber() && node.get(1).isNumber()) {
            return new Range(node.get(0).asDouble(), node.get(1).asDouble());
        }
        return null;
    }
}