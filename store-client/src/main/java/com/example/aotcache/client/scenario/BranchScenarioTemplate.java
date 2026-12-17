package com.example.aotcache.client.scenario;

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
     * Creates a body-less scenario template deriving {@link BranchCategory}, HTTP method,
     * and expected HTTP status directly from {@code branch}.
     */
    public static BranchScenarioTemplate withoutBody(
            ExecutionBranch branch,
            String requestPath,
            String description
    ) {
        Objects.requireNonNull(branch, "branch");
        return new BranchScenarioTemplate(
                branch,
                branch.category(),
                branch.httpMethod(),
                requestPath,
                branch.expectedHttpStatus(),
                Map.of(),
                null,
                description
        );
    }

    /**
     * Creates a JSON-body scenario template deriving {@link BranchCategory}, HTTP method,
     * and expected HTTP status directly from {@code branch}.
     */
    public static BranchScenarioTemplate withBody(
            ExecutionBranch branch,
            String requestPath,
            Object requestBody,
            String description
    ) {
        return withHeadersAndBody(branch, requestPath, Map.of(), requestBody, description);
    }

    /**
     * Creates a scenario template with custom HTTP headers and a JSON request payload,
     * deriving {@link BranchCategory}, HTTP method, and expected HTTP status from {@code branch}.
     */
    public static BranchScenarioTemplate withHeadersAndBody(
            ExecutionBranch branch,
            String requestPath,
            Map<String, String> headers,
            Object requestBody,
            String description
    ) {
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(requestBody, "requestBody");
        return new BranchScenarioTemplate(
                branch,
                branch.category(),
                branch.httpMethod(),
                requestPath,
                branch.expectedHttpStatus(),
                headers,
                requestBody,
                description
        );
    }

    private static BranchScenarioTemplate quoteScenario(
            ExecutionBranch branch,
            PriceQuoteRequest request,
            String description
    ) {
        return withBody(branch, ApiHeaders.PRICING_QUOTE_PATH, request, description);
    }

    private static BranchScenarioTemplate reserveScenario(
            ExecutionBranch branch,
            InventoryReserveRequest request,
            String description
    ) {
        return withBody(branch, ApiHeaders.INVENTORY_RESERVE_PATH, request, description);
    }

    private static BranchScenarioTemplate orderScenario(
            ExecutionBranch branch,
            String idempotencyKey,
            CreateOrderRequest request,
            String description
    ) {
        return withHeadersAndBody(
                branch,
                ApiHeaders.ORDERS_PATH,
                Map.of(ApiHeaders.IDEMPOTENCY_KEY, idempotencyKey),
                request,
                description
        );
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
            case CATALOG_FAST_HOT_LIST -> withoutBody(
                    branch,
                    ApiHeaders.PRODUCTS_PATH + "?featuredOnly=true&page=0&size=20",
                    "Unfiltered featured/hot products fast catalog query"
            );
            case CATALOG_FILTERED_SORTED -> withoutBody(
                    branch,
                    ApiHeaders.PRODUCTS_PATH + "?category=ELECTRONICS&minPrice=25.00&maxPrice=500.00&sort="
                            + ProductSort.PRICE_ASC.name() + "&page=0&size=20",
                    "Filtered category and price-range catalog query with explicit sort"
            );
            case PRODUCT_DETAIL_ACTIVE -> withoutBody(
                    branch,
                    ApiHeaders.PRODUCTS_PATH + "/" + SEED_ACTIVE_SKU,
                    "Active SKU product detail lookup with stock summary"
            );
            case PRODUCT_DETAIL_DISCONTINUED -> withoutBody(
                    branch,
                    ApiHeaders.PRODUCTS_PATH + "/" + SEED_DISCONTINUED_SKU,
                    "Discontinued SKU lookup returning replacement SKU suggestions"
            );
            case PRODUCT_NOT_FOUND -> withoutBody(
                    branch,
                    ApiHeaders.PRODUCTS_PATH + "/" + SEED_MISSING_SKU,
                    "Unknown SKU lookup returning 404 Not Found"
            );
            case QUOTE_STANDARD -> quoteScenario(
                    branch,
                    new PriceQuoteRequest(
                            "cust-std-101",
                            CustomerTier.STANDARD,
                            null,
                            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))
                    ),
                    "Standard customer tier quote with baseline tax and shipping"
            );
            case QUOTE_VIP_TIER -> quoteScenario(
                    branch,
                    new PriceQuoteRequest(
                            "cust-vip-202",
                            CustomerTier.VIP,
                            null,
                            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))
                    ),
                    "VIP/PLATINUM loyalty tier discount quote"
            );
            case QUOTE_PROMO_APPLIED -> quoteScenario(
                    branch,
                    new PriceQuoteRequest(
                            "cust-std-103",
                            CustomerTier.STANDARD,
                            SEED_VALID_PROMO_CODE,
                            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))
                    ),
                    "Valid promo coupon applied to qualifying cart"
            );
            case QUOTE_BULK_DISCOUNT -> quoteScenario(
                    branch,
                    new PriceQuoteRequest(
                            "cust-std-104",
                            CustomerTier.STANDARD,
                            null,
                            List.of(new QuoteItemRequest(SEED_SECONDARY_ACTIVE_SKU, 6))
                    ),
                    "Multi-unit bulk quantity break discount quote"
            );
            case QUOTE_PROMO_REJECTED -> quoteScenario(
                    branch,
                    new PriceQuoteRequest(
                            "cust-std-105",
                            CustomerTier.STANDARD,
                            SEED_EXPIRED_PROMO_CODE,
                            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))
                    ),
                    "Expired or invalid promo code rejected with 422 Unprocessable Entity"
            );
            case INVENTORY_IN_STOCK -> withoutBody(
                    branch,
                    "/api/inventory/" + SEED_ACTIVE_SKU,
                    "Inventory status lookup for SKU comfortably above low-stock threshold"
            );
            case INVENTORY_LOW_STOCK_ALERT -> withoutBody(
                    branch,
                    "/api/inventory/" + SEED_LOW_STOCK_SKU,
                    "Inventory status lookup triggering low-stock scarcity alert"
            );
            case RESERVE_FULL -> reserveScenario(
                    branch,
                    new InventoryReserveRequest(SEED_ACTIVE_SKU, 1, false, "cust-res-" + sequenceIndex),
                    "Full stock reservation when requested quantity is available"
            );
            case RESERVE_PARTIAL_ALLOWED -> reserveScenario(
                    branch,
                    new InventoryReserveRequest(SEED_SCARCE_RESERVE_SKU, 50, true, "cust-part-" + sequenceIndex),
                    "Partial stock allocation when allowPartial=true and stock is scarce"
            );
            case RESERVE_OUT_OF_STOCK -> reserveScenario(
                    branch,
                    new InventoryReserveRequest(SEED_OUT_OF_STOCK_SKU, 2, false, "cust-oos-" + sequenceIndex),
                    "Stock reservation rejected with 409 Conflict when stock is exhausted"
            );
            case ORDER_CREATED_STANDARD -> orderScenario(
                    branch,
                    "idem-std-" + sequenceIndex,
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
            case ORDER_CREATED_EXPEDITED_VIP -> orderScenario(
                    branch,
                    "idem-vip-" + sequenceIndex,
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
            case ORDER_IDEMPOTENT_REPLAY -> orderScenario(
                    branch,
                    SEED_REPLAY_IDEMPOTENCY_KEY,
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
            case ORDER_REJECTED_INSUFFICIENT_STOCK -> orderScenario(
                    branch,
                    "idem-oos-" + sequenceIndex,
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
            case ORDER_VALIDATION_ERROR -> orderScenario(
                    branch,
                    "idem-invalid-" + sequenceIndex,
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
