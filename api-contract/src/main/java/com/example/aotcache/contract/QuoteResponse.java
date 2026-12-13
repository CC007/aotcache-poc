package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Dynamic pricing quote response returned by {@code POST /api/pricing/quote}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record QuoteResponse(
        @JsonProperty("customerId") String customerId,
        @JsonProperty("customerTier") CustomerTier customerTier,
        @JsonProperty("appliedPromoCode") String appliedPromoCode,
        @JsonProperty("lines") List<QuoteLineBreakdown> lines,
        @JsonProperty("subtotal") BigDecimal subtotal,
        @JsonProperty("tierDiscount") BigDecimal tierDiscount,
        @JsonProperty("promoDiscount") BigDecimal promoDiscount,
        @JsonProperty("bulkDiscountTotal") BigDecimal bulkDiscountTotal,
        @JsonProperty("shippingFee") BigDecimal shippingFee,
        @JsonProperty("taxAmount") BigDecimal taxAmount,
        @JsonProperty("grandTotal") BigDecimal grandTotal,
        @JsonProperty("currency") String currency,
        @JsonProperty("quotedAt") Instant quotedAt
) {
    public QuoteResponse {
        lines = lines == null ? List.of() : List.copyOf(lines);
    }
}
