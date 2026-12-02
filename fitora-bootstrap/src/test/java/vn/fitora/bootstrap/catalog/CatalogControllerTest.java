package vn.fitora.bootstrap.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import vn.fitora.bootstrap.security.SecurityConfiguration;
import vn.fitora.fashion.catalog.CatalogException;
import vn.fitora.fashion.catalog.CatalogSearch.Query;
import vn.fitora.fashion.catalog.ProductCatalogRepository;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.fitora.bootstrap.catalog.CatalogController.PRODUCT_SEARCH_PATH;

@WebMvcTest(CatalogController.class)
@Import({CatalogConfiguration.class, SecurityConfiguration.class})
class CatalogControllerTest {
    @MockitoBean
    org.springframework.security.oauth2.jwt.JwtDecoder jwtDecoder;
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ProductCatalogRepository repository;

    @ParameterizedTest
    @CsvSource({"type, SHIRT", "type, ''", "maxPrice, -1", "maxPrice, 2147483648", "maxPrice, 300.00",
            "page, 0", "page, 2147483648", "sort, price"})
    void rejectsInvalidParametersBeforeReadingTheCatalog(String parameter, String value) throws Exception {
        mvc.perform(get(PRODUCT_SEARCH_PATH).queryParam(parameter, value).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_QUERY_PARAMETER"))
                .andExpect(jsonPath("$.parameter").value(parameter));
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsRepeatedParameters() throws Exception {
        mvc.perform(get(PRODUCT_SEARCH_PATH).queryParam("type", "shirt", "pants"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.parameter").value("type"));
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsWritesAndKeepsOtherApplicationRoutesPrivate() throws Exception {
        mvc.perform(post(PRODUCT_SEARCH_PATH).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get(PRODUCT_SEARCH_PATH + "/SHIRT-001")).andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }

    @Test
    void reportsCatalogUnavailabilityWithoutExposingTheCause() throws Exception {
        when(repository.find(new Query(null, null, 1), 0L, 21))
                .thenThrow(CatalogException.unavailable(new RuntimeException("database connection details")));
        mvc.perform(get(PRODUCT_SEARCH_PATH))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CATALOG_UNAVAILABLE"))
                .andExpect(content().string(not(containsString("database connection details"))));
    }

    @Test
    void reportsUnexpectedFailuresWithoutExposingTheCause() throws Exception {
        when(repository.find(new Query(null, null, 1), 0L, 21))
                .thenThrow(new IllegalStateException("internal query details"));
        mvc.perform(get(PRODUCT_SEARCH_PATH))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("internal query details"))));
    }
}
