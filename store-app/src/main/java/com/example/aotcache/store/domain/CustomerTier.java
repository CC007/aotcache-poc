package com.example.aotcache.store.domain;

public enum CustomerTier {
    STANDARD,
    SILVER,
    GOLD,
    VIP,
    PLATINUM;

    public boolean isVipOrHigher() {
        return this == VIP || this == PLATINUM;
    }
}
