package com.example.aotcache.store.contract;

import java.util.List;

public record PricingQuoteRequest(
        List<QuoteLineItemRequest> items,
        String customerTier,
        String promoCode
) {
}
