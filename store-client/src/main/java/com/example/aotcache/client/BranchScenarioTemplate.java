package com.example.aotcache.client;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.QuoteItemRequest;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic scenario request template for a target {@link ExecutionBranch} shared between
 * {@code :integration-tests} and {@code :perf-benchmark}.
 *
 * <p>Provides a canonical HTTP method, concrete request URI path (with query parameters or
 * path variables resolved to deterministic seed identifiers), optional HTTP headers (such as
 * {@link ApiHeaders#IDEMPOTENCY_KEY}), and canonical request payload DTO when applicable.
 */
public record BranchScenarioTemplate(
        ExecutionBranch branch,
        BranchCategory category,
        String httpMethod,
        String requestPath,
        int expectedHttpStatus,
        Map<String, String> headers,
        Object requestBody,
        String description
) {

    public static final String SEED_ACTIVE_SKU = "SKU-HOT-001";
    public static final String SEED_SECONDARY_ACTIVE_SKU = "SKU-HOT-002";
    public static final String SEED_DISCONTINUED_SKU = "SKU-DISC-001";
    public static final String SEED_MISSING_SKU = "SKU-MISSING-999";
    public static final String SEED_LOW_STOCK_SKU = "SKU-LOW-001";
    public static final String SEED_SCARCE_RESERVE_SKU = "SKU-SCARCE-001";
    public static final String SEED_OUT_OF_STOCK_SKU = "SKU-OOS-001";

    public static final String SEED_VALID_PROMO_CODE = "FLASH10";
    public static final String SEED_EXPIRED_PROMO_CODE = "EXPIRED99";
    public static final String SEED_REPLAY_IDEMPOTENCY_KEY = "idem-seed-replay-001";

    public BranchScenarioTemplate {
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(httpMethod, "httpMethod");
        Objects.requireNonNull(requestPath, "requestPath");
        Objects.requireNonNull(description, "description");
        if (httpMethod.isBlank()) {
            throw new IllegalArgumentException("httpMethod must not be blank");
        }
        if (!requestPath.startsWith("/")) {
            throw new IllegalArgumentException("requestPath must start with '/': " + requestPath);
        }
        if (expectedHttpStatus < 100 || expectedHttpStatus > 599) {
            throw new IllegalArgumentException("expectedHttpStatus must be a valid HTTP status code");
        }
        headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    public boolean hasRequestBody() {
        return requestBody != null;
    }

    /**
     * Builds the canonical deterministic scenario template for a given {@link ExecutionBranch}
     * and sequence index (allowing unique idempotency keys on non-replay order creation calls).
     */
    public static BranchScenarioTemplate forBranch(ExecutionBranch branch, int sequenceIndex) {
        Objects.requireNonNull(branch, "branch");
        if (sequenceIndex < 0) {
            throw new IllegalArgumentException("sequenceIndex must be >= 0, got: " + sequenceIndex);
        }

        return switch (branch) {
            case CATALOG_FAST_HOT_LIST -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRODUCTS_PATH + "?featuredOnly=true&page=0&size=20",
                    branch.expectedHttpStatus(),
                    Map.of(),
                    null,
                    "Unfiltered featured/hot products fast catalog query"
            );
            case CATALOG_FILTERED_SORTED -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRODUCTS_PATH + "?category=ELECTRONICS&minPrice=25.00&maxPrice=500.00&sort="
                            + ProductSort.PRICE_ASC.name() + "&page=0&size=20",
                    branch.expectedHttpStatus(),
                    Map.of(),
                    null,
                    "Filtered category and price-range catalog query with explicit sort"
            );
            case PRODUCT_DETAIL_ACTIVE -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRODUCTS_PATH + "/" + SEED_ACTIVE_SKU,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    null,
                    "Active SKU product detail lookup with stock summary"
            );
            case PRODUCT_DETAIL_DISCONTINUED -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRODUCTS_PATH + "/" + SEED_DISCONTINUED_SKU,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    null,
                    "Discontinued SKU lookup returning replacement SKU suggestions"
            );
            case PRODUCT_NOT_FOUND -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRODUCTS_PATH + "/" + SEED_MISSING_SKU,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    null,
                    "Unknown SKU lookup returning 404 Not Found"
            );
            case QUOTE_STANDARD -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRICING_QUOTE_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    new PriceQuoteRequest(
                            "cust-std-101",
                            CustomerTier.STANDARD,
                            null,
                            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))
                    ),
                    "Standard customer tier quote with baseline tax and shipping"
            );
            case QUOTE_VIP_TIER -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRICING_QUOTE_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    new PriceQuoteRequest(
                            "cust-vip-202",
                            CustomerTier.VIP,
                            null,
                            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))
                    ),
                    "VIP/PLATINUM loyalty tier discount quote"
            );
            case QUOTE_PROMO_APPLIED -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRICING_QUOTE_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    new PriceQuoteRequest(
                            "cust-std-103",
                            CustomerTier.STANDARD,
                            SEED_VALID_PROMO_CODE,
                            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))
                    ),
                    "Valid promo coupon applied to qualifying cart"
            );
            case QUOTE_BULK_DISCOUNT -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRICING_QUOTE_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    new PriceQuoteRequest(
                            "cust-std-104",
                            CustomerTier.STANDARD,
                            null,
                            List.of(new QuoteItemRequest(SEED_SECONDARY_ACTIVE_SKU, 6))
                    ),
                    "Multi-unit bulk quantity break discount quote"
            );
            case QUOTE_PROMO_REJECTED -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.PRICING_QUOTE_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    new PriceQuoteRequest(
                            "cust-std-105",
                            CustomerTier.STANDARD,
                            SEED_EXPIRED_PROMO_CODE,
                            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))
                    ),
                    "Expired or invalid promo code rejected with 422 Unprocessable Entity"
            );
            case INVENTORY_IN_STOCK -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    "/api/inventory/" + SEED_ACTIVE_SKU,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    null,
                    "Inventory status lookup for SKU comfortably above low-stock threshold"
            );
            case INVENTORY_LOW_STOCK_ALERT -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    "/api/inventory/" + SEED_LOW_STOCK_SKU,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    null,
                    "Inventory status lookup triggering low-stock scarcity alert"
            );
            case RESERVE_FULL -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.INVENTORY_RESERVE_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    new InventoryReserveRequest(SEED_ACTIVE_SKU, 1, false, "cust-res-" + sequenceIndex),
                    "Full stock reservation when requested quantity is available"
            );
            case RESERVE_PARTIAL_ALLOWED -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.INVENTORY_RESERVE_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    new InventoryReserveRequest(SEED_SCARCE_RESERVE_SKU, 50, true, "cust-part-" + sequenceIndex),
                    "Partial stock allocation when allowPartial=true and stock is scarce"
            );
            case RESERVE_OUT_OF_STOCK -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.INVENTORY_RESERVE_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(),
                    new InventoryReserveRequest(SEED_OUT_OF_STOCK_SKU, 2, false, "cust-oos-" + sequenceIndex),
                    "Stock reservation rejected with 409 Conflict when stock is exhausted"
            );
            case ORDER_CREATED_STANDARD -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.ORDERS_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(ApiHeaders.IDEMPOTENCY_KEY, "idem-std-" + sequenceIndex),
                    new CreateOrderRequest(
                            "cust-ord-std-" + sequenceIndex,
                            CustomerTier.STANDARD,
                            null,
                            "tok_valid_std_" + sequenceIndex,
                            false,
                            List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))
                    ),
                    "Standard transactional checkout persisting Order and OrderLines"
            );
            case ORDER_CREATED_EXPEDITED_VIP -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.ORDERS_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(ApiHeaders.IDEMPOTENCY_KEY, "idem-vip-" + sequenceIndex),
                    new CreateOrderRequest(
                            "cust-ord-vip-" + sequenceIndex,
                            CustomerTier.VIP,
                            SEED_VALID_PROMO_CODE,
                            "tok_valid_vip_" + sequenceIndex,
                            true,
                            List.of(new OrderItemRequest(SEED_SECONDARY_ACTIVE_SKU, 1))
                    ),
                    "VIP expedited priority checkout persisting loyalty points"
            );
            case ORDER_IDEMPOTENT_REPLAY -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.ORDERS_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(ApiHeaders.IDEMPOTENCY_KEY, SEED_REPLAY_IDEMPOTENCY_KEY),
                    new CreateOrderRequest(
                            "cust-ord-replay",
                            CustomerTier.STANDARD,
                            null,
                            "tok_valid_replay_001",
                            false,
                            List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))
                    ),
                    "Duplicate Idempotency-Key checkout returning cached persisted order"
            );
            case ORDER_REJECTED_INSUFFICIENT_STOCK -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.ORDERS_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(ApiHeaders.IDEMPOTENCY_KEY, "idem-oos-" + sequenceIndex),
                    new CreateOrderRequest(
                            "cust-ord-oos-" + sequenceIndex,
                            CustomerTier.STANDARD,
                            null,
                            "tok_valid_oos_" + sequenceIndex,
                            false,
                            List.of(new OrderItemRequest(SEED_OUT_OF_STOCK_SKU, 5))
                    ),
                    "Transactional checkout rolled back due to insufficient stock (409)"
            );
            case ORDER_VALIDATION_ERROR -> new BranchScenarioTemplate(
                    branch,
                    branch.category(),
                    branch.httpMethod(),
                    ApiHeaders.ORDERS_PATH,
                    branch.expectedHttpStatus(),
                    Map.of(ApiHeaders.IDEMPOTENCY_KEY, "idem-invalid-" + sequenceIndex),
                    new CreateOrderRequest(
                            "cust-ord-invalid-" + sequenceIndex,
                            CustomerTier.STANDARD,
                            null,
                            "",
                            false,
                            List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 0))
                    ),
                    "Invalid order payload/quantity/payment token rejected with 400 Bad Request"
            );
        };
    }
}
