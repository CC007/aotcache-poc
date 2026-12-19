package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Pricing quote request payload for {@code POST /api/pricing/quote}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PriceQuoteRequest(
        @JsonProperty("customerId") @Nullable String customerId,
        @JsonProperty("customerTier") @Nullable CustomerTier customerTier,
        @JsonProperty("promoCode") @Nullable String promoCode,
        @JsonProperty("items") @Nullable List<QuoteItemRequest> items
) {
    @SuppressWarnings("Var")
    public PriceQuoteRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }

    @Override
    public List<QuoteItemRequest> items() {
        return items == null ? List.of() : items;
    }
}
