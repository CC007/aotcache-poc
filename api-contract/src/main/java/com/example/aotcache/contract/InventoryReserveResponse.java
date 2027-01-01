package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Flash-sale stock reservation response returned by {@code POST /api/inventory/reserve}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record InventoryReserveResponse(
        @JsonProperty("reservationId") String reservationId,
        @JsonProperty("sku") String sku,
        @JsonProperty("requestedQuantity") int requestedQuantity,
        @JsonProperty("reservedQuantity") int reservedQuantity,
        @JsonProperty("remainingAvailable") int remainingAvailable,
        @JsonProperty("status") ReservationStatus status,
        @JsonProperty("expiresAt") @Nullable Instant expiresAt
) {
}
