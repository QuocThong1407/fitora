package vn.fitora.bootstrap.catalog;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import vn.fitora.fashion.catalog.CatalogSearch;
import vn.fitora.fashion.catalog.ProductCatalogRepository;

@Configuration(proxyBeanMethods = false)
class CatalogConfiguration {
    @Bean
    CatalogSearch catalogSearch(ProductCatalogRepository repository) {
        return new CatalogSearch(repository);
    }
}
