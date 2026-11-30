package vn.fitora.bootstrap.api;

import java.util.List;

/**
 * Numbered page for a load-more endpoint. A null next page marks the end of the results.
 */
public record PagedResponse<T>(List<T> items, Integer nextPage) {
    public PagedResponse {
        items = List.copyOf(items);
    }
}
