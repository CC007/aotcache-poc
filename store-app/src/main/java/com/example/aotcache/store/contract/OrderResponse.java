package com.example.aotcache.store.contract;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResponse(
        String orderId,
        String idempotencyKey,
        String customerId,
        String customerTier,
        String status,
        boolean expedited,
        int loyaltyPointsEarned,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal taxAmount,
        BigDecimal shippingAmount,
        BigDecimal totalAmount,
        Instant createdAt,
        List<OrderLineResponse> lines,
        ExecutionBranch branch
) {
    public record OrderLineResponse(
            String sku,
            String productName,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal
    ) {
    }
}
