package com.example.aotcache.store.contract;

public record InventoryReserveRequest(
        String sku,
        int quantity,
        boolean allowPartial
) {
}
