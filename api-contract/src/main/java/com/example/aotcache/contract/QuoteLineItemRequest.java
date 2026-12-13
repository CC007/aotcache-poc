package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Line item input for {@code POST /api/pricing/quote}.
 */
public record QuoteLineItemRequest(
        @JsonProperty("sku") String sku,
        @JsonProperty("quantity") int quantity
) {
}
