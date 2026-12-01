// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/SizeChartProvider.java
package vn.fitora.fashion.fit;

import java.util.Optional;
import java.util.UUID;

public interface SizeChartProvider {
    /** Rỗng nếu không có sản phẩm hoặc size_chart không đọc được. */
    Optional<ProductSizeChart> find(UUID productId);
}