package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Transactional order creation request payload for {@code POST /api/orders}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CreateOrderRequest(
        @JsonProperty("customerId") String customerId,
        @JsonProperty("customerTier") CustomerTier customerTier,
        @JsonProperty("promoCode") String promoCode,
        @JsonProperty("paymentToken") String paymentToken,
        @JsonProperty("expeditedShipping") boolean expeditedShipping,
        @JsonProperty("items") List<OrderItemRequest> items
) {
    public CreateOrderRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
