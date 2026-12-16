package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Exhaustive enumeration of the 20 architectural execution branches reported via {@link ApiHeaders#EXECUTION_BRANCH},
 * grouped across {@link BranchDomain#CATALOG} (5), {@link BranchDomain#PRICING} (5),
 * {@link BranchDomain#INVENTORY} (5), and {@link BranchDomain#ORDERS} (5).
 */
public enum ExecutionBranch {

    // 1. Catalog Domain (5 branches, 70% domain share)
    CATALOG_FAST_HOT_LIST(BranchDomain.CATALOG, "GET", ApiHeaders.PRODUCTS_PATH, 200),
    CATALOG_FILTERED_SORTED(BranchDomain.CATALOG, "GET", ApiHeaders.PRODUCTS_PATH, 200),
    PRODUCT_DETAIL_ACTIVE(BranchDomain.CATALOG, "GET", ApiHeaders.PRODUCT_DETAIL_PATH_TEMPLATE, 200),
    PRODUCT_DETAIL_DISCONTINUED(BranchDomain.CATALOG, "GET", ApiHeaders.PRODUCT_DETAIL_PATH_TEMPLATE, 200),
    PRODUCT_NOT_FOUND(BranchDomain.CATALOG, "GET", ApiHeaders.PRODUCT_DETAIL_PATH_TEMPLATE, 404),

    // 2. Pricing Quote Domain (5 branches, 15% domain share)
    QUOTE_STANDARD(BranchDomain.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 200),
    QUOTE_VIP_TIER(BranchDomain.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 200),
    QUOTE_PROMO_APPLIED(BranchDomain.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 200),
    QUOTE_BULK_DISCOUNT(BranchDomain.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 200),
    QUOTE_PROMO_REJECTED(BranchDomain.PRICING, "POST", ApiHeaders.PRICING_QUOTE_PATH, 422),

    // 3. Inventory Domain (5 branches, 8% domain share)
    INVENTORY_IN_STOCK(BranchDomain.INVENTORY, "GET", ApiHeaders.INVENTORY_STATUS_PATH_TEMPLATE, 200),
    INVENTORY_LOW_STOCK_ALERT(BranchDomain.INVENTORY, "GET", ApiHeaders.INVENTORY_STATUS_PATH_TEMPLATE, 200),
    RESERVE_FULL(BranchDomain.INVENTORY, "POST", ApiHeaders.INVENTORY_RESERVE_PATH, 200),
    RESERVE_PARTIAL_ALLOWED(BranchDomain.INVENTORY, "POST", ApiHeaders.INVENTORY_RESERVE_PATH, 200),
    RESERVE_OUT_OF_STOCK(BranchDomain.INVENTORY, "POST", ApiHeaders.INVENTORY_RESERVE_PATH, 409),

    // 4. Orders Domain (5 branches, 7% domain share)
    ORDER_CREATED_STANDARD(BranchDomain.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 201),
    ORDER_CREATED_EXPEDITED_VIP(BranchDomain.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 201),
    ORDER_IDEMPOTENT_REPLAY(BranchDomain.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 200),
    ORDER_REJECTED_INSUFFICIENT_STOCK(BranchDomain.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 409),
    ORDER_VALIDATION_ERROR(BranchDomain.ORDERS, "POST", ApiHeaders.ORDERS_PATH, 400);

    private final BranchDomain domain;
    private final String httpMethod;
    private final String endpointTemplate;
    private final int expectedHttpStatus;

    ExecutionBranch(BranchDomain domain, String httpMethod, String endpointTemplate, int expectedHttpStatus) {
        this.domain = Objects.requireNonNull(domain, "domain");
        this.httpMethod = Objects.requireNonNull(httpMethod, "httpMethod");
        this.endpointTemplate = Objects.requireNonNull(endpointTemplate, "endpointTemplate");
        this.expectedHttpStatus = expectedHttpStatus;
    }

    public BranchDomain domain() {
        return domain;
    }

    public BranchCategory category() {
        return domain.toCategory();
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

    public static List<ExecutionBranch> byDomain(BranchDomain domain) {
        Objects.requireNonNull(domain, "domain");
        return Arrays.stream(values())
                .filter(branch -> branch.domain == domain)
                .toList();
    }

    public static List<ExecutionBranch> byCategory(BranchCategory category) {
        Objects.requireNonNull(category, "category");
        return Arrays.stream(values())
                .filter(branch -> branch.domain.toCategory() == category)
                .toList();
    }

    @JsonCreator
    public static ExecutionBranch fromHeaderValue(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            throw new IllegalArgumentException("ExecutionBranch header value must not be null or blank");
        }
        String normalized = headerValue.trim().toUpperCase(Locale.ROOT);
        try {
            return ExecutionBranch.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown execution branch: '" + headerValue + "'", ex);
        }
    }
}
