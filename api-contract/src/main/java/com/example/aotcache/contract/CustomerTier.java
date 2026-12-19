package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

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

    @JsonCreator
    public static CustomerTier fromString(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return STANDARD;
        }
        return CustomerTier.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
