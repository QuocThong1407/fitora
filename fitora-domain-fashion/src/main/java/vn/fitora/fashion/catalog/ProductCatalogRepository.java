package vn.fitora.fashion.catalog;

import java.util.List;

public interface ProductCatalogRepository {
    /**
     * Finds matching products, ordered by availability, ascending price and ascending code,
     * before applying the offset and limit.
     */
    List<Product> find(CatalogSearch.Query query, long offset, int limit);
}
