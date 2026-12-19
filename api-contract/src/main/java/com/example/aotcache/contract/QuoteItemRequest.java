package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

/**
 * Line item input for {@code POST /api/pricing/quote}.
 */
public record QuoteItemRequest(
        @JsonProperty("sku") @Nullable String sku,
        @JsonProperty("quantity") int quantity
) {
}
