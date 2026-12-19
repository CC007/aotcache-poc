package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Detailed product representation for {@code GET /api/products/{sku}}, including replacement
 * SKU recommendations when {@link ProductStatus#DISCONTINUED}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductDetailResponse(
        @JsonProperty("sku") String sku,
        @JsonProperty("name") String name,
        @JsonProperty("description") String description,
        @JsonProperty("category") String category,
        @JsonProperty("unitPrice") BigDecimal unitPrice,
        @JsonProperty("status") ProductStatus status,
        @JsonProperty("featured") boolean featured,
        @JsonProperty("popularityScore") int popularityScore,
        @JsonProperty("availableStock") int availableStock,
        @JsonProperty("lowStock") boolean lowStock,
        @JsonProperty("replacementSkus") @Nullable List<String> replacementSkus
) {
    @SuppressWarnings("Var")
    public ProductDetailResponse {
        replacementSkus = replacementSkus == null ? List.of() : List.copyOf(replacementSkus);
    }

    @Override
    public List<String> replacementSkus() {
        return replacementSkus == null ? List.of() : replacementSkus;
    }
}
