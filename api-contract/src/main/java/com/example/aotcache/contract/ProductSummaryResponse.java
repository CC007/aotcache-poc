package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Lightweight product item representation returned in catalog browse/search responses.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductSummaryResponse(
        @JsonProperty("sku") String sku,
        @JsonProperty("name") String name,
        @JsonProperty("category") String category,
        @JsonProperty("unitPrice") BigDecimal unitPrice,
        @JsonProperty("status") ProductStatus status,
        @JsonProperty("featured") boolean featured,
        @JsonProperty("popularityScore") int popularityScore,
        @JsonProperty("availableStock") int availableStock
) {
}
