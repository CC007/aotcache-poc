package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.jspecify.annotations.Nullable;

/**
 * Line item input for {@code POST /api/pricing/quote}.
 */
public record QuoteItemRequest(
        @JsonProperty("sku") @NotBlank(message = "Quote line item SKU must not be blank") @Nullable String sku,
        @JsonProperty("quantity") @Positive(message = "Quote line item quantity must be positive") int quantity
) {
}
