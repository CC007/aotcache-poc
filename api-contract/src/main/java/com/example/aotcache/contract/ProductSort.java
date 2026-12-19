package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Supported catalog query sort modes for {@code GET /api/products}.
 */
public enum ProductSort {

    PRICE_ASC,
    PRICE_DESC,
    POPULARITY;

    @JsonCreator
    public static ProductSort fromString(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return POPULARITY;
        }
        return ProductSort.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
