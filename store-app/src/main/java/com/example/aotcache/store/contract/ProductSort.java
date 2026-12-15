package com.example.aotcache.store.contract;

import java.util.Locale;

public enum ProductSort {
    PRICE_ASC,
    PRICE_DESC,
    POPULARITY;

    public static ProductSort fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return POPULARITY;
        }
        return ProductSort.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
