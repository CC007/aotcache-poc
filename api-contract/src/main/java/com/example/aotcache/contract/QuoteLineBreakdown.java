package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Computed pricing breakdown for a single SKU line in {@link PriceQuoteResponse}.
 */
public record QuoteLineBreakdown(
        @JsonProperty("sku") String sku,
        @JsonProperty("productName") String productName,
        @JsonProperty("quantity") int quantity,
        @JsonProperty("unitPrice") BigDecimal unitPrice,
        @JsonProperty("lineSubtotal") BigDecimal lineSubtotal,
        @JsonProperty("bulkDiscount") BigDecimal bulkDiscount,
        @JsonProperty("lineTotal") BigDecimal lineTotal
) {
}
