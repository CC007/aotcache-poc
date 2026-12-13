package com.example.aotcache.contract;

/**
 * Shared HTTP header and API path constants across the AOTCache retail benchmark suite.
 */
public final class ApiHeaders {

    public static final String EXECUTION_BRANCH = "X-Execution-Branch";
    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    public static final String HEALTH_PATH = "/api/health";
    public static final String PRODUCTS_PATH = "/api/products";
    public static final String PRODUCT_DETAIL_PATH_TEMPLATE = "/api/products/{sku}";
    public static final String PRICING_QUOTE_PATH = "/api/pricing/quote";
    public static final String INVENTORY_STATUS_PATH_TEMPLATE = "/api/inventory/{sku}";
    public static final String INVENTORY_RESERVE_PATH = "/api/inventory/reserve";
    public static final String ORDERS_PATH = "/api/orders";
    public static final String ORDER_DETAIL_PATH_TEMPLATE = "/api/orders/{orderId}";

    private ApiHeaders() {
    }
}
