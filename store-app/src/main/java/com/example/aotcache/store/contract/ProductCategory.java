package com.example.aotcache.store.contract;

import java.util.Locale;

public enum ProductCategory {
    ELECTRONICS,
    APPAREL,
    HOME,
    GAMING,
    OUTDOORS;

    public static ProductCategory fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Category must not be blank");
        }
        return ProductCategory.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
