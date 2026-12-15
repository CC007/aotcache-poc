package com.example.aotcache.store.contract;

public record QuoteLineItemRequest(
        String sku,
        int quantity
) {
}
