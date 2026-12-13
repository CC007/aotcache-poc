package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Flash-sale stock reservation request payload for {@code POST /api/inventory/reserve}.
 */
public record InventoryReserveRequest(
        @JsonProperty("sku") String sku,
        @JsonProperty("requestedQuantity") int requestedQuantity,
        @JsonProperty("allowPartial") boolean allowPartial,
        @JsonProperty("customerId") String customerId
) {
}
