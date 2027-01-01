package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Exhaustive enumeration of the 22 architectural execution branches reported via {@link ApiHeaders#EXECUTION_BRANCH},
 * grouped across {@link BranchCategory#CATALOG} (5), {@link BranchCategory#PRICING} (5),
 * {@link BranchCategory#INVENTORY} (5), and {@link BranchCategory#ORDERS} (7).
 */
public enum ExecutionBranch {

    // 1. Catalog Domain (5 branches)
    CATALOG_FAST_HOT_LIST(BranchCategory.CATALOG, "GET", ApiPaths.PRODUCTS, 200),
    CATALOG_FILTERED_SORTED(BranchCategory.CATALOG, "GET", ApiPaths.PRODUCTS, 200),
    PRODUCT_DETAIL_ACTIVE(BranchCategory.CATALOG, "GET", ApiPaths.PRODUCT_BY_SKU_TEMPLATE, 200),
    PRODUCT_DETAIL_DISCONTINUED(BranchCategory.CATALOG, "GET", ApiPaths.PRODUCT_BY_SKU_TEMPLATE, 200),
    PRODUCT_NOT_FOUND(BranchCategory.CATALOG, "GET", ApiPaths.PRODUCT_BY_SKU_TEMPLATE, 404),

    // 2. Pricing Quote Domain (5 branches)
    QUOTE_STANDARD(BranchCategory.PRICING, "POST", ApiPaths.PRICING_QUOTE, 200),
    QUOTE_VIP_TIER(BranchCategory.PRICING, "POST", ApiPaths.PRICING_QUOTE, 200),
    QUOTE_PROMO_APPLIED(BranchCategory.PRICING, "POST", ApiPaths.PRICING_QUOTE, 200),
    QUOTE_BULK_DISCOUNT(BranchCategory.PRICING, "POST", ApiPaths.PRICING_QUOTE, 200),
    QUOTE_PROMO_REJECTED(BranchCategory.PRICING, "POST", ApiPaths.PRICING_QUOTE, 422),

    // 3. Inventory Domain (5 branches)
    INVENTORY_IN_STOCK(BranchCategory.INVENTORY, "GET", ApiPaths.INVENTORY_BY_SKU_TEMPLATE, 200),
    INVENTORY_LOW_STOCK_ALERT(BranchCategory.INVENTORY, "GET", ApiPaths.INVENTORY_BY_SKU_TEMPLATE, 200),
    RESERVE_FULL(BranchCategory.INVENTORY, "POST", ApiPaths.INVENTORY_RESERVE, 200),
    RESERVE_PARTIAL_ALLOWED(BranchCategory.INVENTORY, "POST", ApiPaths.INVENTORY_RESERVE, 200),
    RESERVE_OUT_OF_STOCK(BranchCategory.INVENTORY, "POST", ApiPaths.INVENTORY_RESERVE, 409),

    // 4. Orders Domain (7 branches)
    ORDER_CREATED_STANDARD(BranchCategory.ORDERS, "POST", ApiPaths.ORDERS, 201),
    ORDER_CREATED_EXPEDITED_VIP(BranchCategory.ORDERS, "POST", ApiPaths.ORDERS, 201),
    ORDER_IDEMPOTENT_REPLAY(BranchCategory.ORDERS, "POST", ApiPaths.ORDERS, 200),
    ORDER_REJECTED_INSUFFICIENT_STOCK(BranchCategory.ORDERS, "POST", ApiPaths.ORDERS, 409),
    ORDER_VALIDATION_ERROR(BranchCategory.ORDERS, "POST", ApiPaths.ORDERS, 400),
    ORDER_FOUND(BranchCategory.ORDERS, "GET", ApiPaths.ORDER_BY_ID_TEMPLATE, 200),
    ORDER_NOT_FOUND(BranchCategory.ORDERS, "GET", ApiPaths.ORDER_BY_ID_TEMPLATE, 404);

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

    public static Optional<ExecutionBranch> findByHeaderValue(@Nullable String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return Optional.empty();
        }
        var normalized = headerValue.trim().toUpperCase(Locale.ROOT);
        for (var branch : values()) {
            if (branch.name().equals(normalized)) {
                return Optional.of(branch);
            }
        }
        return Optional.empty();
    }

    @JsonCreator
    private static ExecutionBranch fromJsonValue(@Nullable String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("ExecutionBranch JSON value must not be null or blank");
        }
        return findByHeaderValue(value)
                .orElseThrow(() -> new IllegalArgumentException("Unknown execution branch: '" + value + "'"));
    }
}
