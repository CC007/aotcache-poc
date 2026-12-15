package com.example.aotcache.store.contract;

public record InventoryStatusResponse(
        String sku,
        int availableStock,
        int reservedStock,
        int lowStockThreshold,
        boolean lowStockAlert,
        ExecutionBranch branch
) {
}
