package com.example.aotcache.store.contract;

import java.math.BigDecimal;
import java.util.List;

public record PricingQuoteResponse(
        List<PricedLineItemResponse> lines,
        BigDecimal subtotal,
        BigDecimal discountAmount,
        BigDecimal taxAmount,
        BigDecimal shippingAmount,
        BigDecimal totalAmount,
        String appliedTier,
        String appliedPromoCode,
        ExecutionBranch branch
) {
    public record PricedLineItemResponse(
            String sku,
            String name,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal lineSubtotal
    ) {
    }
}
