package vn.fitora.bootstrap.catalog;

import vn.fitora.fashion.catalog.Product;

record ProductResponse(String code, String name, String type, int priceVnd, Availability availability) {
    static ProductResponse from(Product product) {
        return new ProductResponse(product.code(), product.name(), product.type(), product.priceVnd(),
                product.inStock() ? Availability.IN_STOCK : Availability.OUT_OF_STOCK);
    }

    enum Availability {
        IN_STOCK,
        OUT_OF_STOCK
    }
}
