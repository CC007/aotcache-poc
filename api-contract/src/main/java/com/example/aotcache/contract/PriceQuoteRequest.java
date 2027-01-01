package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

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
        if (items == null) {
            items = List.of();
        } else if (items.stream().anyMatch(Objects::isNull)) {
            // Preserve null elements for container-element validation; List.copyOf rejects them.
            items = Collections.unmodifiableList(new ArrayList<>(items));
        } else {
            // List.copyOf can reuse recognized immutable lists and snapshots mutable inputs.
            items = List.copyOf(items);
        }
    }
}
