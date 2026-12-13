package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * Catalog listing/search envelope returned by {@code GET /api/products}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CatalogPageResponse(
        @JsonProperty("items") List<ProductSummaryResponse> items,
        @JsonProperty("totalElements") long totalElements,
        @JsonProperty("categoryFilter") String categoryFilter,
        @JsonProperty("minPrice") BigDecimal minPrice,
        @JsonProperty("maxPrice") BigDecimal maxPrice,
        @JsonProperty("sort") ProductSort sort,
        @JsonProperty("hotList") boolean hotList
) {
    public CatalogPageResponse {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
