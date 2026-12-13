package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Order detail & checkout response returned by {@code POST /api/orders} and {@code GET /api/orders/{orderId}}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderResponse(
        @JsonProperty("orderId") String orderId,
        @JsonProperty("idempotencyKey") String idempotencyKey,
        @JsonProperty("idempotentReplay") boolean idempotentReplay,
        @JsonProperty("customerId") String customerId,
        @JsonProperty("customerTier") CustomerTier customerTier,
        @JsonProperty("status") OrderStatus status,
        @JsonProperty("expedited") boolean expedited,
        @JsonProperty("loyaltyPointsEarned") int loyaltyPointsEarned,
        @JsonProperty("lines") List<OrderLineResponse> lines,
        @JsonProperty("subtotal") BigDecimal subtotal,
        @JsonProperty("discountTotal") BigDecimal discountTotal,
        @JsonProperty("shippingFee") BigDecimal shippingFee,
        @JsonProperty("taxAmount") BigDecimal taxAmount,
        @JsonProperty("grandTotal") BigDecimal grandTotal,
        @JsonProperty("createdAt") Instant createdAt
) {
    public OrderResponse {
        lines = lines == null ? List.of() : List.copyOf(lines);
    }
}
