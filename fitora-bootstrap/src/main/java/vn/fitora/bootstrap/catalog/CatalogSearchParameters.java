package vn.fitora.bootstrap.catalog;

import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.util.MultiValueMap;

import vn.fitora.bootstrap.api.InvalidRequestParameterException;
import vn.fitora.fashion.catalog.CatalogSearch.Query;

final class CatalogSearchParameters {
    private static final Set<String> QUERY_PARAMETERS = Set.of("type", "maxPrice", "page");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    private static final String INVALID_INTEGER = "Use decimal digits within the supported integer range.";

    private CatalogSearchParameters() {
    }

    static Query parse(MultiValueMap<String, String> parameters) {
        for (var parameter : parameters.entrySet()) {
            if (!QUERY_PARAMETERS.contains(parameter.getKey())) {
                throw new InvalidRequestParameterException(parameter.getKey(), "Unknown query parameter.");
            }
            if (parameter.getValue().size() != 1) {
                throw new InvalidRequestParameterException(parameter.getKey(), "Supply this query parameter once.");
            }
        }

        Integer maxPrice = optionalInteger(parameters, "maxPrice");
        Integer pageNumber = optionalInteger(parameters, "page");
        return new Query(parameters.getFirst("type"), maxPrice, pageNumber == null ? 1 : pageNumber);
    }

    private static Integer optionalInteger(MultiValueMap<String, String> parameters, String name) {
        String value = parameters.getFirst(name);
        if (value == null) {
            return null;
        }
        if (!DIGITS.matcher(value).matches()) {
            throw new InvalidRequestParameterException(name, INVALID_INTEGER);
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException failure) {
            throw new InvalidRequestParameterException(name, INVALID_INTEGER);
        }
    }
}
