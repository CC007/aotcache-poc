package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Persisted order line representation returned in {@link OrderResponse}.
 */
public record OrderLineResponse(
        @JsonProperty("sku") String sku,
        @JsonProperty("productName") String productName,
        @JsonProperty("quantity") int quantity,
        @JsonProperty("unitPrice") BigDecimal unitPrice,
        @JsonProperty("lineTotal") BigDecimal lineTotal
) {
}
