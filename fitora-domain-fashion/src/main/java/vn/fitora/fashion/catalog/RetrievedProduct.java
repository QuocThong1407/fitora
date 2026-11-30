// fitora-domain-fashion/src/main/java/vn/fitora/fashion/catalog/RetrievedProduct.java
package vn.fitora.fashion.catalog;

import java.util.List;
import java.util.UUID;

/** Sản phẩm tìm được kèm độ tương đồng cosine (0..1, càng cao càng giống). */
public record RetrievedProduct(
        UUID id,
        String name,
        String category,
        Gender gender,
        String description,
        List<String> styleTags,
        long price,
        double score) {
}