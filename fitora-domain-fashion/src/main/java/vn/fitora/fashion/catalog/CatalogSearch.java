package vn.fitora.fashion.catalog;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public final class CatalogSearch {
    private static final int PAGE_SIZE = 20;

    private final ProductCatalogRepository repository;

    public CatalogSearch(ProductCatalogRepository repository) {
        this.repository = Objects.requireNonNull(repository);
    }

    public Page search(Query query) {
        long offset = (query.page() - 1L) * PAGE_SIZE;
        List<Product> products = repository.find(query, offset, PAGE_SIZE + 1);
        if (products.size() <= PAGE_SIZE) {
            return new Page(products, null);
        }
        return new Page(products.subList(0, PAGE_SIZE), query.page() + 1);
    }

    public record Query(String type, Integer maxPrice, int page) {
        private static final Pattern PRODUCT_TYPE = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

        public Query {
            if (type != null && (type.length() > 40 || !PRODUCT_TYPE.matcher(type).matches())) {
                throw CatalogException.invalidQuery("type", "Use a product type code such as shirt or shoes.");
            }
            if (maxPrice != null && maxPrice < 0) {
                throw CatalogException.invalidQuery("maxPrice", "Use a non-negative integer price in VND.");
            }
            if (page < 1) {
                throw CatalogException.invalidQuery("page", "Use a page number greater than zero.");
            }
        }
    }

    public record Page(List<Product> items, Integer nextPage) {
        public Page {
            items = List.copyOf(items);
        }
    }
}
