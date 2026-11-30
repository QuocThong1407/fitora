// fitora-domain-fashion/src/main/java/vn/fitora/fashion/catalog/ProductFilter.java
package vn.fitora.fashion.catalog;

import java.util.List;

/**
 * Bộ lọc khi tìm sản phẩm. Trường null/rỗng nghĩa là không lọc. Giá tính bằng
 * VND.
 */
public record ProductFilter(Gender gender, Long minPrice, Long maxPrice, List<String> styleTags) {
    public ProductFilter {
        styleTags = styleTags == null ? List.of() : List.copyOf(styleTags);
    }

    public static ProductFilter none() {
        return new ProductFilter(null, null, null, List.of());
    }
}