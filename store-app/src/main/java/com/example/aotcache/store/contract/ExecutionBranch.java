package com.example.aotcache.store.contract;

public enum ExecutionBranch {
    // Catalog Browsing & Search
    CATALOG_FAST_HOT_LIST,
    CATALOG_FILTERED_SORTED,
    PRODUCT_DETAIL_ACTIVE,
    PRODUCT_DETAIL_DISCONTINUED,
    PRODUCT_NOT_FOUND,

    // Dynamic Pricing Quote
    QUOTE_PROMO_REJECTED,
    QUOTE_VIP_TIER,
    QUOTE_PROMO_APPLIED,
    QUOTE_BULK_DISCOUNT,
    QUOTE_STANDARD,

    // Inventory & Flash Reservation
    INVENTORY_IN_STOCK,
    INVENTORY_LOW_STOCK_ALERT,
    RESERVE_FULL,
    RESERVE_PARTIAL_ALLOWED,
    RESERVE_OUT_OF_STOCK,

    // Transactional Checkout & Lookup
    ORDER_VALIDATION_ERROR,
    ORDER_IDEMPOTENT_REPLAY,
    ORDER_REJECTED_INSUFFICIENT_STOCK,
    ORDER_CREATED_EXPEDITED_VIP,
    ORDER_CREATED_STANDARD,
    ORDER_FOUND,
    ORDER_NOT_FOUND,

    // Readiness & Telemetry
    HEALTH_READY;

    public static final String HEADER_NAME = "X-Execution-Branch";
}
