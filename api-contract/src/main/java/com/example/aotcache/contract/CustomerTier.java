package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

/**
 * Customer loyalty tiers recognized by the dynamic pricing and order checkout engines.
 */
public enum CustomerTier {

    STANDARD,
    VIP,
    PLATINUM;

    public boolean isVipOrHigher() {
        return this == VIP || this == PLATINUM;
    }

    public boolean isLoyaltyTier() {
        return isVipOrHigher();
    }

    @JsonCreator
    public static CustomerTier fromString(String value) {
        if (value == null || value.isBlank()) {
            return STANDARD;
        }
        return CustomerTier.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
