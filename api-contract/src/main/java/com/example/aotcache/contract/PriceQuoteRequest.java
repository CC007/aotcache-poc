package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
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
        @JsonProperty("items") @NotEmpty(message = "Quote request must contain at least one item")
        @Nullable List<@NotNull @Valid QuoteItemRequest> items
) {
    @SuppressWarnings("Var")
    public PriceQuoteRequest {
        try {
            items = items == null ? List.of() : List.copyOf(items);
        } catch (NullPointerException ex) {
            throw new IllegalArgumentException("Quote line items must not contain null", ex);
        }
    }

    @Override
    public List<QuoteItemRequest> items() {
        return items == null ? List.of() : items;
    }
}
