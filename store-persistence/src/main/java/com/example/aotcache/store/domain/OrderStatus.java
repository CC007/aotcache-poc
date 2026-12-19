package com.example.aotcache.store.domain;

/**
 * Persistence-layer lifecycle status of a persisted customer order.
 */
public enum OrderStatus {
    CONFIRMED,
    EXPEDITED_VIP,
    REJECTED_OUT_OF_STOCK,
    CANCELLED
}
