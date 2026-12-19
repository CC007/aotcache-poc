package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Catalog listing/search envelope returned by {@code GET /api/products}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CatalogPageResponse(
        @JsonProperty("items") @Nullable List<ProductSummaryResponse> items,
        @JsonProperty("totalElements") long totalElements,
        @JsonProperty("categoryFilter") @Nullable String categoryFilter,
        @JsonProperty("minPrice") @Nullable BigDecimal minPrice,
        @JsonProperty("maxPrice") @Nullable BigDecimal maxPrice,
        @JsonProperty("sort") ProductSort sort,
        @JsonProperty("hotList") boolean hotList
) {
    @SuppressWarnings("Var")
    public CatalogPageResponse {
        items = items == null ? List.of() : List.copyOf(items);
    }

    @Override
    public List<ProductSummaryResponse> items() {
        return items == null ? List.of() : items;
    }
}
