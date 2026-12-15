package com.example.aotcache.store.contract;

import java.util.Locale;

public enum CustomerTier {
    STANDARD,
    VIP,
    PLATINUM;

    public boolean isVipEligible() {
        return this == VIP || this == PLATINUM;
    }

    public static CustomerTier fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return STANDARD;
        }
        return CustomerTier.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
