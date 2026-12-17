package com.example.aotcache.client.workload;

import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ProductSort;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Query parameters for {@code GET /api/products}.
 *
 * <p>An unfiltered default query hits {@code CATALOG_FAST_HOT_LIST}, while specifying a category,
 * price filter, or explicit sort hits {@code CATALOG_FILTERED_SORTED}.
 */
public record CatalogQueryParams(
        String category,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        ProductSort sort,
        Integer page,
        Integer size
) {

    public CatalogQueryParams {
        if (page != null && page < 0) {
            throw new IllegalArgumentException("page must be >= 0: " + page);
        }
        if (size != null && size <= 0) {
            throw new IllegalArgumentException("size must be > 0: " + size);
        }
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new IllegalArgumentException("minPrice (" + minPrice + ") must be <= maxPrice (" + maxPrice + ")");
        }
    }

    public static CatalogQueryParams hotList() {
        return new CatalogQueryParams(null, null, null, null, null, null);
    }

    public static CatalogQueryParams filtered(
            String category,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            ProductSort sort,
            int page,
            int size
    ) {
        return new CatalogQueryParams(category, minPrice, maxPrice, sort, page, size);
    }

    public boolean isFilteredOrSorted() {
        return (category != null && !category.isBlank())
                || minPrice != null
                || maxPrice != null
                || sort != null;
    }

    public String toQueryString() {
        List<String> params = new ArrayList<>(6);
        if (category != null && !category.isBlank()) {
            params.add("category=" + encode(category));
        }
        if (minPrice != null) {
            params.add("minPrice=" + encode(minPrice.toPlainString()));
        }
        if (maxPrice != null) {
            params.add("maxPrice=" + encode(maxPrice.toPlainString()));
        }
        if (sort != null) {
            params.add("sort=" + encode(sort.name()));
        }
        if (page != null) {
            params.add("page=" + page);
        }
        if (size != null) {
            params.add("size=" + size);
        }
        return String.join("&", params);
    }

    public String toRequestPath() {
        String query = toQueryString();
        return query.isEmpty() ? ApiPaths.PRODUCTS : ApiPaths.PRODUCTS + "?" + query;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
