package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Stock level response returned by {@code GET /api/inventory/{sku}}.
 */
public record InventoryStatusResponse(
        @JsonProperty("sku") String sku,
        @JsonProperty("availableQuantity") int availableQuantity,
        @JsonProperty("reservedQuantity") int reservedQuantity,
        @JsonProperty("scarcityThreshold") int scarcityThreshold,
        @JsonProperty("lowStockAlert") boolean lowStockAlert,
        @JsonProperty("updatedAt") Instant updatedAt
) {
}
