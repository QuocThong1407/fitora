package vn.fitora.fashion.catalog;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import vn.fitora.core.tool.Tool;

public final class CatalogSearchTool implements Tool<CatalogSearch.Query, CatalogSearch.Page> {
    public static final String NAME = "search_catalog";
    private static final Definition DEFINITION = new Definition(NAME,
            "Find catalog products by optional type and budget.",
            Map.of("type", "object", "additionalProperties", false, "properties", Map.of(
                    "type", Map.of("type", "string", "description", "Product type code, such as shirt or shoes."),
                    "maxPrice", Map.of("type", "integer", "minimum", 0, "maximum", Integer.MAX_VALUE,
                            "description", "Inclusive maximum price in VND."))));

    private final CatalogSearch catalog;

    public CatalogSearchTool(CatalogSearch catalog) {
        this.catalog = Objects.requireNonNull(catalog);
    }

    @Override
    public Definition definition() {
        return DEFINITION;
    }

    @Override
    public CatalogSearch.Query validateInput(Map<String, Object> arguments) {
        for (String name : arguments.keySet()) {
            if (!"type".equals(name) && !"maxPrice".equals(name)) {
                throw new IllegalArgumentException("Unknown catalog argument");
            }
        }
        String type = null;
        if (arguments.containsKey("type")) {
            if (!(arguments.get("type") instanceof String code)) {
                throw new IllegalArgumentException("Expected a product type code");
            }
            type = code;
        }
        Integer maxPrice = arguments.containsKey("maxPrice") ? price(arguments.get("maxPrice")) : null;
        return new CatalogSearch.Query(type, maxPrice, 1);
    }

    private static int price(Object value) {
        return switch (value) {
            case Integer integer -> integer;
            case Long longValue -> Math.toIntExact(longValue);
            case BigInteger integer -> integer.intValueExact();
            case BigDecimal decimal -> decimal.intValueExact();
            case null, default -> throw new IllegalArgumentException("Expected an integer price in VND");
        };
    }

    @Override
    public CatalogSearch.Page execute(CatalogSearch.Query query) {
        return catalog.search(query);
    }

    @Override
    public Map<String, Object> validateOutput(CatalogSearch.Query query, CatalogSearch.Page page) {
        List<Product> products = page.items();
        if (products.size() > CatalogSearch.PAGE_SIZE) throw new IllegalArgumentException("Too many products");
        Set<String> seen = new HashSet<>();
        boolean seenOutOfStock = false;
        for (Product product : products) {
            if (blank(product.code()) || !seen.add(product.code()) || blank(product.name())
                    || blank(product.type()) || product.priceVnd() < 0
                    || (query.type() != null && !query.type().equals(product.type()))
                    || (query.maxPrice() != null && product.priceVnd() > query.maxPrice())
                    || (seenOutOfStock && product.inStock())) {
                throw new IllegalArgumentException("Invalid catalog product");
            }
            seenOutOfStock |= !product.inStock();
        }
        return Map.of("products", products.stream().map(product -> Map.<String, Object>of(
                "code", product.code(), "name", product.name(), "type", product.type(),
                "priceVnd", product.priceVnd(), "inStock", product.inStock())).toList());
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
