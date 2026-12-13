package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Line item input for transactional checkout {@code POST /api/orders}.
 */
public record OrderItemRequest(
        @JsonProperty("sku") String sku,
        @JsonProperty("quantity") int quantity
) {
}
