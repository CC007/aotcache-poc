package com.example.aotcache.store.contract;

public record InventoryReserveResponse(
        String reservationId,
        String sku,
        int requestedQuantity,
        int reservedQuantity,
        int remainingAvailableStock,
        boolean partial,
        ExecutionBranch branch
) {
}
