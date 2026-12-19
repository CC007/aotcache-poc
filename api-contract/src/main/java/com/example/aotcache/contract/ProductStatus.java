package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Lifecycle state of a catalog product SKU.
 */
public enum ProductStatus {

    ACTIVE,
    DISCONTINUED;

    @JsonCreator
    public static ProductStatus fromString(@Nullable String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("ProductStatus must not be null or blank");
        }
        return ProductStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
