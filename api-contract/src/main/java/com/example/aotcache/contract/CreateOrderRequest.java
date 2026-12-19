package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Transactional order creation request payload for {@code POST /api/orders}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CreateOrderRequest(
        @JsonProperty("customerId") @Nullable String customerId,
        @JsonProperty("customerTier") @Nullable CustomerTier customerTier,
        @JsonProperty("promoCode") @Nullable String promoCode,
        @JsonProperty("paymentToken") @Nullable String paymentToken,
        @JsonProperty("expeditedShipping") boolean expeditedShipping,
        @JsonProperty("items") @Nullable List<OrderItemRequest> items
) {
    @SuppressWarnings("Var")
    public CreateOrderRequest {
        items = items == null ? List.of() : List.copyOf(items);
    }

    @Override
    public List<OrderItemRequest> items() {
        return items == null ? List.of() : items;
    }
}
