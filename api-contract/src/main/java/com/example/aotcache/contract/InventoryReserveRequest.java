package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

/**
 * Flash-sale stock reservation request payload for {@code POST /api/inventory/reserve}.
 */
public record InventoryReserveRequest(
        @JsonProperty("sku") @Nullable String sku,
        @JsonProperty("requestedQuantity") int requestedQuantity,
        @JsonProperty("allowPartial") boolean allowPartial,
        @JsonProperty("customerId") @Nullable String customerId
) {
}
