package com.example.aotcache.store.domain;

/**
 * Persistence-layer customer loyalty tier stored on persisted orders.
 */
public enum CustomerTier {
    STANDARD,
    VIP,
    PLATINUM;

    public boolean isVipOrHigher() {
        return this == VIP || this == PLATINUM;
    }
}
