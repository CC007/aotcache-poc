package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Exhaustive enumeration of the 20 architectural execution branches reported via {@link ApiHeaders#EXECUTION_BRANCH},
 * grouped across {@link BranchCategory#CATALOG} (5), {@link BranchCategory#PRICING} (5),
 * {@link BranchCategory#INVENTORY} (5), and {@link BranchCategory#ORDERS} (5).
 */
public enum ExecutionBranch {

    // 1. Catalog Domain (5 branches)
    CATALOG_FAST_HOT_LIST(BranchCategory.CATALOG, "GET", ApiHeaders.PRODUCTS_PATH, 200),
    CATALOG_FILTERED_SORTED(BranchCategory.CATALOG, "GET", ApiHeaders.PRODUCTS_PATH, 200),
    PRODUCT_DETAIL_ACTIVE(BranchCategory.CATALOG, "GET", ApiHeaders.PRODUCT_DETAIL_PATH_TEMPLATE, 200),
    PRODUCT_DETAIL_DISCONTINUED(BranchCategory.CATALOG, "GET", ApiHeaders.PRODUCT_DETAIL_PATH_TEMPLATE, 200),
    PRODUCT_NOT_FOUND(BranchCategory.CATALOG, "GET", ApiHeaders.PRODUCT_DETAIL_PATH_TEMPLATE, 404),

    // 2. Pricing Quote Domain (5 branches)
    QUOTE_STANDARD(BranchCategory.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 200),
    QUOTE_VIP_TIER(BranchCategory.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 200),
    QUOTE_PROMO_APPLIED(BranchCategory.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 200),
    QUOTE_BULK_DISCOUNT(BranchCategory.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 200),
    QUOTE_PROMO_REJECTED(BranchCategory.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 422),

    // 3. Inventory Domain (5 branches)
    INVENTORY_IN_STOCK(BranchCategory.INVENTORY, "GET", ApiHeaders.INVENTORY_STATUS_PATH_TEMPLATE, 200),
    INVENTORY_LOW_STOCK_ALERT(BranchCategory.INVENTORY, "GET", ApiHeaders.INVENTORY_STATUS_PATH_TEMPLATE, 200),
    RESERVE_FULL(BranchCategory.INVENTORY, "POST", ApiHeaders.INVENTORY_RESERVE_PATH, 200),
    RESERVE_PARTIAL_ALLOWED(BranchCategory.INVENTORY, "POST", ApiHeaders.INVENTORY_RESERVE_PATH, 200),
    RESERVE_OUT_OF_STOCK(BranchCategory.INVENTORY, "POST", ApiHeaders.INVENTORY_RESERVE_PATH, 409),

    // 4. Orders Domain (5 branches)
    ORDER_CREATED_STANDARD(BranchCategory.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 201),
    ORDER_CREATED_EXPEDITED_VIP(BranchCategory.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 201),
    ORDER_IDEMPOTENT_REPLAY(BranchCategory.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 200),
    ORDER_REJECTED_INSUFFICIENT_STOCK(BranchCategory.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 409),
    ORDER_VALIDATION_ERROR(BranchCategory.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 400);

    private final BranchCategory category;
    private final String httpMethod;
    private final String endpointTemplate;
    private final int expectedHttpStatus;

    ExecutionBranch(BranchCategory category, String httpMethod, String endpointTemplate, int expectedHttpStatus) {
        this.category = Objects.requireNonNull(category, "category");
        this.httpMethod = Objects.requireNonNull(httpMethod, "httpMethod");
        this.endpointTemplate = Objects.requireNonNull(endpointTemplate, "endpointTemplate");
        this.expectedHttpStatus = expectedHttpStatus;
    }

    public BranchCategory category() {
        return category;
    }

    public String httpMethod() {
        return httpMethod;
    }

    public String endpointTemplate() {
        return endpointTemplate;
    }

    public String endpointPattern() {
        return endpointTemplate;
    }

    public int expectedHttpStatus() {
        return expectedHttpStatus;
    }

    public boolean isErrorBranch() {
        return expectedHttpStatus >= 400;
    }

    public boolean isSuccessStatus() {
        return expectedHttpStatus >= 200 && expectedHttpStatus < 300;
    }

    public String headerValue() {
        return name();
    }

    public static List<ExecutionBranch> byCategory(BranchCategory category) {
        Objects.requireNonNull(category, "category");
        return Arrays.stream(values())
                .filter(branch -> branch.category == category)
                .toList();
    }

    public static Optional<ExecutionBranch> findByHeaderValue(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return Optional.empty();
        }
        String normalized = headerValue.trim().toUpperCase(Locale.ROOT);
        for (ExecutionBranch branch : values()) {
            if (branch.name().equals(normalized)) {
                return Optional.of(branch);
            }
        }
        return Optional.empty();
    }

    @JsonCreator
    public static ExecutionBranch fromHeaderValue(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            throw new IllegalArgumentException("ExecutionBranch header value must not be null or blank");
        }
        return findByHeaderValue(headerValue)
                .orElseThrow(() -> new IllegalArgumentException("Unknown execution branch: '" + headerValue + "'"));
    }
}
