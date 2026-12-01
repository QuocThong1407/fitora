// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/seed/SeedProduct.java
package vn.fitora.infrastructure.seed;

import java.util.List;
import tools.jackson.databind.JsonNode;

record SeedProduct(
        String name,
        String category,
        String productType,
        Boolean inStock,
        String gender,
        String description,
        List<String> styleTags,
        long price,
        JsonNode sizeChart) {
}
