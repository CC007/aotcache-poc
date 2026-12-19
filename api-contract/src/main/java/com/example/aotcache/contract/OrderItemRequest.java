package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

/**
 * Line item input for transactional checkout {@code POST /api/orders}.
 */
public record OrderItemRequest(
        @JsonProperty("sku") @Nullable String sku,
        @JsonProperty("quantity") int quantity
) {
}
