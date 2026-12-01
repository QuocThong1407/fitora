// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/ProductSizeChart.java
package vn.fitora.fashion.fit;

import java.util.List;
import java.util.UUID;

public record ProductSizeChart(
        UUID productId,
        String productName,
        String category,
        List<SizeEntry> sizes) {
}