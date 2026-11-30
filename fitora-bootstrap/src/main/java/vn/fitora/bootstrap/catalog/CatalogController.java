package vn.fitora.bootstrap.catalog;

import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.fitora.bootstrap.api.PagedResponse;
import vn.fitora.fashion.catalog.CatalogSearch;

@RestController
public class CatalogController {
    public static final String PRODUCT_SEARCH_PATH = "/api/catalog/products";

    private final CatalogSearch catalogSearch;

    CatalogController(CatalogSearch catalogSearch) {
        this.catalogSearch = catalogSearch;
    }

    @GetMapping(path = PRODUCT_SEARCH_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    PagedResponse<ProductResponse> search(@RequestParam MultiValueMap<String, String> parameters) {
        CatalogSearch.Page page = catalogSearch.search(CatalogSearchParameters.parse(parameters));
        return new PagedResponse<>(page.items().stream().map(ProductResponse::from).toList(), page.nextPage());
    }
}
