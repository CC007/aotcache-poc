package com.example.aotcache.contract;

/**
 * Shared HTTP header and API path constants across the AOTCache retail benchmark suite.
 */
public final class ApiHeaders {

    /**
     * Response header identifying the business execution branch exercised by a request.
     */
    public static final String EXECUTION_BRANCH = "X-Execution-Branch";

    /**
     * Request header supplying an idempotency token for safe order creation retries.
     */
    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    public static final String HEALTH_PATH = ApiPaths.HEALTH;
    public static final String PRODUCTS_PATH = ApiPaths.PRODUCTS;
    public static final String PRODUCT_DETAIL_PATH_TEMPLATE = ApiPaths.PRODUCT_BY_SKU_TEMPLATE;
    public static final String PRICING_QUOTE_PATH = ApiPaths.PRICING_QUOTE;
    public static final String INVENTORY_STATUS_PATH_TEMPLATE = ApiPaths.INVENTORY_BY_SKU_TEMPLATE;
    public static final String INVENTORY_RESERVE_PATH = ApiPaths.INVENTORY_RESERVE;
    public static final String ORDERS_PATH = ApiPaths.ORDERS;
    public static final String ORDER_DETAIL_PATH_TEMPLATE = ApiPaths.ORDER_BY_ID_TEMPLATE;

    private ApiHeaders() {
    }
}
