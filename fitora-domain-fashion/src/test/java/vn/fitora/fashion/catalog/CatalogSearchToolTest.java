package vn.fitora.fashion.catalog;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import vn.fitora.core.tool.ToolCall;
import vn.fitora.core.tool.ToolFailure;
import vn.fitora.core.tool.ToolRuntime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogSearchToolTest {
    @Test
    void rejectsUnsupportedOrMalformedArgumentsBeforeReadingCatalog() {
        AtomicInteger reads = new AtomicInteger();
        var runtime = runtime((query, offset, limit) -> {
            reads.incrementAndGet();
            return List.of();
        });
        Map<String, Object> nullPrice = new HashMap<>();
        nullPrice.put("maxPrice", null);

        for (Map<String, Object> arguments : List.<Map<String, Object>>of(
                Map.of("page", 2), Map.of("type", "has spaces"), Map.of("maxPrice", -1), nullPrice,
                Map.of("maxPrice", new BigDecimal("10.5")), Map.of("maxPrice", 2_147_483_648L))) {
            assertFailure(runtime, arguments, ToolFailure.Reason.INVALID_INPUT);
        }
        assertThat(reads).hasValue(0);
    }

    @Test
    void rejectsRowsThatDoNotMatchTheContractAndKeepsLookupFailureDistinct() {
        var query = Map.<String, Object>of("type", "shirt", "maxPrice", 150);
        Product available = new Product("SHIRT-1", "Shirt", "shirt", 150, true);
        Product unavailable = new Product("SHIRT-2", "Linen shirt", "shirt", 100, false);
        for (List<Product> rows : List.of(List.of(available, available), List.of(unavailable, available),
                List.of(new Product("SHIRT-3", "Over budget", "shirt", 151, true)),
                List.of(new Product("DRESS-1", "Wrong type", "dress", 100, true)))) {
            assertFailure(runtime((filter, offset, limit) -> rows), query, ToolFailure.Reason.INVALID_OUTPUT);
        }
        assertFailure(runtime((filter, offset, limit) -> {
            throw CatalogException.unavailable(new IllegalStateException("sensitive backend detail"));
        }), query, ToolFailure.Reason.EXECUTION_FAILED);
    }

    private static ToolRuntime runtime(ProductCatalogRepository repository) {
        return new ToolRuntime(List.of(new CatalogSearchTool(new CatalogSearch(repository))),
                Map.of("stylist", Set.of(CatalogSearchTool.NAME)));
    }

    private static void assertFailure(ToolRuntime runtime, Map<String, Object> arguments, ToolFailure.Reason reason) {
        assertThatThrownBy(() -> runtime.run("stylist",
                (messages, tools, timeout) -> Optional.of(new ToolCall(CatalogSearchTool.NAME, arguments)),
                List.of(), null))
                .isInstanceOfSatisfying(ToolFailure.class, failure -> {
                    assertThat(failure.reason()).isEqualTo(reason);
                    assertThat(failure.getCause()).isNull();
                });
    }
}
