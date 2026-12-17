package com.example.aotcache.contract;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Wire-level business execution branches emitted via {@link ApiHeaders#EXECUTION_BRANCH}.
 */
public enum ExecutionBranch {

    // Catalog Domain
    CATALOG_FAST_HOT_LIST(BranchDomain.CATALOG, "GET", ApiPaths.PRODUCTS, 200),
    CATALOG_FILTERED_SORTED(BranchDomain.CATALOG, "GET", ApiPaths.PRODUCTS, 200),
    PRODUCT_DETAIL_ACTIVE(BranchDomain.CATALOG, "GET", ApiPaths.PRODUCT_BY_SKU_TEMPLATE, 200),
    PRODUCT_DETAIL_DISCONTINUED(BranchDomain.CATALOG, "GET", ApiPaths.PRODUCT_BY_SKU_TEMPLATE, 200),
    PRODUCT_NOT_FOUND(BranchDomain.CATALOG, "GET", ApiPaths.PRODUCT_BY_SKU_TEMPLATE, 404),

    // Pricing Quote Domain
    QUOTE_STANDARD(BranchDomain.PRICING, "POST", ApiPaths.PRICING_QUOTE, 200),
    QUOTE_VIP_TIER(BranchDomain.PRICING, "POST", ApiPaths.PRICING_QUOTE, 200),
    QUOTE_PROMO_APPLIED(BranchDomain.PRICING, "POST", ApiPaths.PRICING_QUOTE, 200),
    QUOTE_BULK_DISCOUNT(BranchDomain.PRICING, "POST", ApiPaths.PRICING_QUOTE, 200),
    QUOTE_PROMO_REJECTED(BranchDomain.PRICING, "POST", ApiPaths.PRICING_QUOTE, 422),

    // Inventory Domain
    INVENTORY_IN_STOCK(BranchDomain.INVENTORY, "GET", ApiPaths.INVENTORY_BY_SKU_TEMPLATE, 200),
    INVENTORY_LOW_STOCK_ALERT(BranchDomain.INVENTORY, "GET", ApiPaths.INVENTORY_BY_SKU_TEMPLATE, 200),
    RESERVE_FULL(BranchDomain.INVENTORY, "POST", ApiPaths.INVENTORY_RESERVE, 200),
    RESERVE_PARTIAL_ALLOWED(BranchDomain.INVENTORY, "POST", ApiPaths.INVENTORY_RESERVE, 200),
    RESERVE_OUT_OF_STOCK(BranchDomain.INVENTORY, "POST", ApiPaths.INVENTORY_RESERVE, 409),

    // Orders Domain
    ORDER_CREATED_STANDARD(BranchDomain.ORDERS, "POST", ApiPaths.ORDERS, 201),
    ORDER_CREATED_EXPEDITED_VIP(BranchDomain.ORDERS, "POST", ApiPaths.ORDERS, 201),
    ORDER_IDEMPOTENT_REPLAY(BranchDomain.ORDERS, "POST", ApiPaths.ORDERS, 200),
    ORDER_REJECTED_INSUFFICIENT_STOCK(BranchDomain.ORDERS, "POST", ApiPaths.ORDERS, 409),
    ORDER_VALIDATION_ERROR(BranchDomain.ORDERS, "POST", ApiPaths.ORDERS, 400),
    ORDER_FOUND(BranchDomain.ORDERS, "GET", ApiPaths.ORDER_BY_ID_TEMPLATE, 200),
    ORDER_NOT_FOUND(BranchDomain.ORDERS, "GET", ApiPaths.ORDER_BY_ID_TEMPLATE, 404);

    private final BranchDomain domain;
    private final String httpMethod;
    private final String routeTemplate;
    private final int expectedHttpStatus;

    ExecutionBranch(
            BranchDomain domain,
            String httpMethod,
            String routeTemplate,
            int expectedHttpStatus
    ) {
        this.domain = Objects.requireNonNull(domain, "domain must not be null");
        this.httpMethod = Objects.requireNonNull(httpMethod, "httpMethod must not be null");
        this.routeTemplate = Objects.requireNonNull(routeTemplate, "routeTemplate must not be null");
        this.expectedHttpStatus = expectedHttpStatus;
    }

    public BranchDomain domain() {
        return domain;
    }

    public String httpMethod() {
        return httpMethod;
    }

    public String routeTemplate() {
        return routeTemplate;
    }

    public int expectedHttpStatus() {
        return expectedHttpStatus;
    }

    public String headerValue() {
        return name();
    }

    public boolean isErrorBranch() {
        return expectedHttpStatus >= 400;
    }

    public static List<ExecutionBranch> byDomain(BranchDomain domain) {
        Objects.requireNonNull(domain, "domain must not be null");
        return Arrays.stream(values())
                .filter(branch -> branch.domain == domain)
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

    public static ExecutionBranch fromHeaderValue(String headerValue) {
        return findByHeaderValue(headerValue)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown " + ApiHeaders.EXECUTION_BRANCH + " header value: '" + headerValue + "'"
                ));
    }
}
