package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pricing quote request payload for {@code POST /api/pricing/quote}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PriceQuoteRequest(
        @JsonProperty("customerId") String customerId,
        @JsonProperty("customerTier") CustomerTier customerTier,
        @JsonProperty("promoCode") String promoCode,
        @JsonProperty("items") @NotEmpty(message = "Quote request must contain at least one item")
        List<@NotNull @Valid QuoteItemRequest> items
) {
    public PriceQuoteRequest {
        // Preserve null elements for container-element validation; List.copyOf rejects them immediately.
        items = items == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(items));
    }
}
