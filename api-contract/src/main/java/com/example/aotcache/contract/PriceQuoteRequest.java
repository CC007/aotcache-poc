package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Pricing quote request payload for {@code POST /api/pricing/quote}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PriceQuoteRequest(
        @JsonProperty("customerId") String customerId,
        @JsonProperty("customerTier") CustomerTier customerTier,
        @JsonProperty("promoCode") String promoCode,
        @JsonProperty("items") List<QuoteItemRequest> items
) {
    public PriceQuoteRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
