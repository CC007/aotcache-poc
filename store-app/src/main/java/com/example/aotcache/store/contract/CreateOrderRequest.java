package com.example.aotcache.store.contract;

import java.util.List;

public record CreateOrderRequest(
        String customerId,
        String customerTier,
        boolean expedited,
        String promoCode,
        String paymentToken,
        String idempotencyKey,
        List<OrderItemRequest> items
) {
    public record OrderItemRequest(
            String sku,
            int quantity
    ) {
    }
}
