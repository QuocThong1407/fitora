// fitora-domain-fashion/src/main/java/vn/fitora/fashion/catalog/ProductRetriever.java
package vn.fitora.fashion.catalog;

import java.util.List;

public interface ProductRetriever {
    /**
     * Top-k sản phẩm gần nhất với vector truy vấn, đã lọc, sắp xếp giảm dần theo
     * score.
     */
    List<RetrievedProduct> search(float[] queryEmbedding, ProductFilter filter, int topK);
}