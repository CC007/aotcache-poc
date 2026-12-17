package com.example.aotcache.contract;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Canonical REST endpoint paths and URI path helpers for the retail store API.
 */
public final class ApiPaths {

    public static final String PRODUCTS = "/api/products";
    public static final String PRODUCT_BY_SKU_TEMPLATE = "/api/products/{sku}";

    public static final String PRICING_QUOTE = "/api/pricing/quote";

    public static final String INVENTORY_BY_SKU_TEMPLATE = "/api/inventory/{sku}";
    public static final String INVENTORY_RESERVE = "/api/inventory/reserve";

    public static final String ORDERS = "/api/orders";
    public static final String ORDER_BY_ID_TEMPLATE = "/api/orders/{orderId}";

    public static final String HEALTH = "/api/health";
    public static final String ACTUATOR_HEALTH = "/actuator/health";
    public static final String ACTUATOR_SHUTDOWN = "/actuator/shutdown";

    private ApiPaths() {
    }

    public static String productBySku(String sku) {
        return PRODUCTS + "/" + encodeSegment(sku, "sku");
    }

    public static String inventoryBySku(String sku) {
        return "/api/inventory/" + encodeSegment(sku, "sku");
    }

    public static String orderById(String orderId) {
        return ORDERS + "/" + encodeSegment(orderId, "orderId");
    }

    private static String encodeSegment(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
