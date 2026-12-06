// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/cache/CachingProductCatalogRepository.java
package vn.fitora.infrastructure.cache;

import com.hazelcast.map.IMap;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.fashion.catalog.CatalogSearch;
import vn.fitora.fashion.catalog.Product;
import vn.fitora.fashion.catalog.ProductCatalogRepository;

/** Cache-aside decorator. Any cache failure falls back to the database. */
public final class CachingProductCatalogRepository implements ProductCatalogRepository {
    public static final String MAP_NAME = "catalog-products";

    private final ProductCatalogRepository delegate;
    private final IMap<String, String> cache;
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final CacheCounters counters = new CacheCounters();

    public CachingProductCatalogRepository(ProductCatalogRepository delegate, IMap<String, String> cache) {
        this.delegate = delegate;
        this.cache = cache;
    }

    public CacheCounters counters() {
        return counters;
    }

    @Override
    public List<Product> find(CatalogSearch.Query query, long offset, int limit) {
        String key = key(query, offset, limit);
        List<Product> cached = read(key);
        if (cached != null) {
            counters.hit();
            return cached;
        }
        counters.miss();
        List<Product> result = delegate.find(query, offset, limit);
        write(key, result);
        return result;
    }

    private List<Product> read(String key) {
        try {
            String json = cache.get(key);
            return json == null ? null : List.of(mapper.readValue(json, Product[].class));
        } catch (RuntimeException e) {
            counters.error();
            return null;
        }
    }

    private void write(String key, List<Product> products) {
        try {
            cache.set(key, mapper.writeValueAsString(products));
        } catch (RuntimeException e) {
            counters.error();
        }
    }

    private static String key(CatalogSearch.Query query, long offset, int limit) {
        return (query.type() == null ? "-" : query.type())
                + "|" + (query.maxPrice() == null ? "-" : query.maxPrice())
                + "|" + offset + "|" + limit;
    }
}