package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Persisted order lifecycle status.
 */
public enum OrderStatus {

    CONFIRMED,
    EXPEDITED_VIP,
    REJECTED_OUT_OF_STOCK,
    CANCELLED;

    @JsonCreator
    public static OrderStatus fromString(@Nullable String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("OrderStatus must not be null or blank");
        }
        return OrderStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
