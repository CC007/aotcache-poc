package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Order detail & checkout response returned by {@code POST /api/orders} and {@code GET /api/orders/{orderId}}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderResponse(
        @JsonProperty("orderId") String orderId,
        @JsonProperty("idempotencyKey") @Nullable String idempotencyKey,
        @JsonProperty("idempotentReplay") boolean idempotentReplay,
        @JsonProperty("customerId") String customerId,
        @JsonProperty("customerTier") CustomerTier customerTier,
        @JsonProperty("status") OrderStatus status,
        @JsonProperty("expedited") boolean expedited,
        @JsonProperty("loyaltyPointsEarned") int loyaltyPointsEarned,
        @JsonProperty("lines") @Nullable List<OrderLineResponse> lines,
        @JsonProperty("subtotal") BigDecimal subtotal,
        @JsonProperty("discountTotal") BigDecimal discountTotal,
        @JsonProperty("shippingFee") BigDecimal shippingFee,
        @JsonProperty("taxAmount") BigDecimal taxAmount,
        @JsonProperty("grandTotal") BigDecimal grandTotal,
        @JsonProperty("createdAt") Instant createdAt
) {
    @SuppressWarnings("Var")
    public OrderResponse {
        lines = lines == null ? List.of() : List.copyOf(lines);
    }

    @Override
    public List<OrderLineResponse> lines() {
        return lines == null ? List.of() : lines;
    }
}
