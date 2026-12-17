package com.example.aotcache.client.workload;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.OrderCreateRequest;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.QuoteLineItemRequest;
import com.example.aotcache.contract.QuoteRequest;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

/**
 * Canonical request-scenario templates for all 20 {@link ExecutionBranch} paths, plus deterministic
 * order-lookup helper requests aligned with {@link StoreFixtureConventions}.
 *
 * <p>Each template provides both a deterministic zero-arg {@link #defaultRequest()} (with a fresh
 * sequence counter for mutating order keys when needed via {@link #nextRequest(RandomGenerator, long)})
 * and seeded state-safe request generation rotating across high-stock SKUs so benchmark sequences and
 * property tests remain repeatable without prematurely exhausting seeded inventory.
 */
public enum BranchScenarioTemplate {

    // 1. Catalog Domain (5 branches)
    CATALOG_FAST_HOT_LIST(
            ExecutionBranch.CATALOG_FAST_HOT_LIST,
            "Unfiltered featured hot-catalog request"
    ) {
        @Override
        public ScenarioRequest.CatalogListRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            return new ScenarioRequest.CatalogListRequest(
                    branch(),
                    CatalogQueryParams.hotList()
            );
        }
    },

    CATALOG_FILTERED_SORTED(
            ExecutionBranch.CATALOG_FILTERED_SORTED,
            "Category and price-range filtered catalog query with explicit sort"
    ) {
        @Override
        public ScenarioRequest.CatalogListRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            List<String> categories = StoreFixtureConventions.CATEGORIES;
            String category = categories.get(random.nextInt(categories.size()));
            ProductSort[] sorts = ProductSort.values();
            ProductSort sort = sorts[random.nextInt(sorts.length)];
            BigDecimal minPrice = StoreFixtureConventions.DEFAULT_FILTER_MIN_PRICE;
            BigDecimal maxPrice = StoreFixtureConventions.DEFAULT_FILTER_MAX_PRICE;
            return new ScenarioRequest.CatalogListRequest(
                    branch(),
                    CatalogQueryParams.filtered(category, minPrice, maxPrice, sort, 0, 20)
            );
        }
    },

    PRODUCT_DETAIL_ACTIVE(
            ExecutionBranch.PRODUCT_DETAIL_ACTIVE,
            "Product detail lookup for an active seeded SKU"
    ) {
        @Override
        public ScenarioRequest.ProductDetailRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.activeCatalogSku(random);
            return new ScenarioRequest.ProductDetailRequest(branch(), sku);
        }
    },

    PRODUCT_DETAIL_DISCONTINUED(
            ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED,
            "Product detail lookup for a discontinued SKU with replacement recommendations"
    ) {
        @Override
        public ScenarioRequest.ProductDetailRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.discontinuedSku(random);
            return new ScenarioRequest.ProductDetailRequest(branch(), sku);
        }
    },

    PRODUCT_NOT_FOUND(
            ExecutionBranch.PRODUCT_NOT_FOUND,
            "Product detail lookup for an unseeded missing SKU"
    ) {
        @Override
        public ScenarioRequest.ProductDetailRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.missingSku(random);
            return new ScenarioRequest.ProductDetailRequest(branch(), sku);
        }
    },

    // 2. Pricing Quote Domain (5 branches)
    QUOTE_STANDARD(
            ExecutionBranch.QUOTE_STANDARD,
            "Standard tier pricing quote without promo code or bulk discount"
    ) {
        @Override
        public ScenarioRequest.PricingQuoteScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.highStockSku(random);
            int quantity = random.nextInt(1, 3);
            QuoteRequest payload = new QuoteRequest(
                    "cust-std-" + (1000 + (Math.abs(sequenceNumber) % 900)),
                    CustomerTier.STANDARD,
                    null,
                    List.of(new QuoteLineItemRequest(sku, quantity))
            );
            return new ScenarioRequest.PricingQuoteScenarioRequest(branch(), payload);
        }
    },

    QUOTE_VIP_TIER(
            ExecutionBranch.QUOTE_VIP_TIER,
            "VIP/Platinum loyalty tier pricing quote without promo code"
    ) {
        @Override
        public ScenarioRequest.PricingQuoteScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.highStockSku(random);
            CustomerTier tier = random.nextBoolean() ? CustomerTier.VIP : CustomerTier.PLATINUM;
            int quantity = random.nextInt(1, 4);
            QuoteRequest payload = new QuoteRequest(
                    "cust-vip-" + (100 + (Math.abs(sequenceNumber) % 500)),
                    tier,
                    null,
                    List.of(new QuoteLineItemRequest(sku, quantity))
            );
            return new ScenarioRequest.PricingQuoteScenarioRequest(branch(), payload);
        }
    },

    QUOTE_PROMO_APPLIED(
            ExecutionBranch.QUOTE_PROMO_APPLIED,
            "Pricing quote applying a valid active coupon meeting minimum spend"
    ) {
        @Override
        public ScenarioRequest.PricingQuoteScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String skuA = StoreFixtureConventions.highStockSku(random);
            String skuB = StoreFixtureConventions.highStockSku(random);
            List<String> promos = StoreFixtureConventions.VALID_PROMO_CODES;
            String promoCode = promos.get(random.nextInt(promos.size()));
            // Keep individual line quantities below bulk threshold while ensuring multi-line subtotal exceeds minimum spend
            List<QuoteLineItemRequest> items = skuA.equals(skuB)
                    ? List.of(new QuoteLineItemRequest(skuA, 4))
                    : List.of(new QuoteLineItemRequest(skuA, 2), new QuoteLineItemRequest(skuB, 2));
            QuoteRequest payload = new QuoteRequest(
                    "cust-promo-" + (100 + (Math.abs(sequenceNumber) % 500)),
                    CustomerTier.STANDARD,
                    promoCode,
                    items
            );
            return new ScenarioRequest.PricingQuoteScenarioRequest(branch(), payload);
        }
    },

    QUOTE_BULK_DISCOUNT(
            ExecutionBranch.QUOTE_BULK_DISCOUNT,
            "Standard tier pricing quote meeting multi-unit bulk quantity break"
    ) {
        @Override
        public ScenarioRequest.PricingQuoteScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.highStockSku(random);
            int quantity = StoreFixtureConventions.BULK_DISCOUNT_MIN_QUANTITY + random.nextInt(0, 6);
            QuoteRequest payload = new QuoteRequest(
                    "cust-bulk-" + (100 + (Math.abs(sequenceNumber) % 500)),
                    CustomerTier.STANDARD,
                    null,
                    List.of(new QuoteLineItemRequest(sku, quantity))
            );
            return new ScenarioRequest.PricingQuoteScenarioRequest(branch(), payload);
        }
    },

    QUOTE_PROMO_REJECTED(
            ExecutionBranch.QUOTE_PROMO_REJECTED,
            "Pricing quote rejected (422) due to expired or invalid promo code"
    ) {
        @Override
        public ScenarioRequest.PricingQuoteScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.highStockSku(random);
            List<String> rejectedPromos = StoreFixtureConventions.REJECTED_PROMO_CODES;
            String promoCode = rejectedPromos.get(random.nextInt(rejectedPromos.size()));
            QuoteRequest payload = new QuoteRequest(
                    "cust-rejected-promo-" + (100 + (Math.abs(sequenceNumber) % 500)),
                    CustomerTier.STANDARD,
                    promoCode,
                    List.of(new QuoteLineItemRequest(sku, 1))
            );
            return new ScenarioRequest.PricingQuoteScenarioRequest(branch(), payload);
        }
    },

    // 3. Inventory Domain (5 branches)
    INVENTORY_IN_STOCK(
            ExecutionBranch.INVENTORY_IN_STOCK,
            "Inventory status lookup for a healthy high-stock SKU"
    ) {
        @Override
        public ScenarioRequest.InventoryStatusScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            return new ScenarioRequest.InventoryStatusScenarioRequest(
                    branch(),
                    StoreFixtureConventions.highStockSku(random)
            );
        }
    },

    INVENTORY_LOW_STOCK_ALERT(
            ExecutionBranch.INVENTORY_LOW_STOCK_ALERT,
            "Inventory status lookup for a SKU at or below its low-stock threshold"
    ) {
        @Override
        public ScenarioRequest.InventoryStatusScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            return new ScenarioRequest.InventoryStatusScenarioRequest(
                    branch(),
                    StoreFixtureConventions.lowStockSku(random)
            );
        }
    },

    RESERVE_FULL(
            ExecutionBranch.RESERVE_FULL,
            "Full stock reservation of 1 unit against high-stock benchmark SKU pool"
    ) {
        @Override
        public ScenarioRequest.InventoryReserveScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.highStockSku(random);
            InventoryReserveRequest payload = new InventoryReserveRequest(
                    sku,
                    1,
                    false,
                    "cust-res-full-" + (1000 + (Math.abs(sequenceNumber) % 900))
            );
            return new ScenarioRequest.InventoryReserveScenarioRequest(branch(), payload);
        }
    },

    RESERVE_PARTIAL_ALLOWED(
            ExecutionBranch.RESERVE_PARTIAL_ALLOWED,
            "Partial reservation with allowPartial=true against scarce partial-stock SKU pool"
    ) {
        @Override
        public ScenarioRequest.InventoryReserveScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.partialStockSku(random);
            InventoryReserveRequest payload = new InventoryReserveRequest(
                    sku,
                    StoreFixtureConventions.EXCESSIVE_QUANTITY,
                    true,
                    "cust-res-partial-" + (1000 + (Math.abs(sequenceNumber) % 900))
            );
            return new ScenarioRequest.InventoryReserveScenarioRequest(branch(), payload);
        }
    },

    RESERVE_OUT_OF_STOCK(
            ExecutionBranch.RESERVE_OUT_OF_STOCK,
            "Reservation attempt against depleted zero-stock SKU returning 409 Conflict"
    ) {
        @Override
        public ScenarioRequest.InventoryReserveScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.outOfStockSku(random);
            InventoryReserveRequest payload = new InventoryReserveRequest(
                    sku,
                    1,
                    false,
                    "cust-res-oos-" + (1000 + (Math.abs(sequenceNumber) % 900))
            );
            return new ScenarioRequest.InventoryReserveScenarioRequest(branch(), payload);
        }
    },

    // 4. Orders Domain (5 branches)
    ORDER_CREATED_STANDARD(
            ExecutionBranch.ORDER_CREATED_STANDARD,
            "Standard transactional checkout with unique Idempotency-Key"
    ) {
        @Override
        public ScenarioRequest.OrderCreateScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.highStockSku(random);
            String idempotencyKey = StoreFixtureConventions.freshIdempotencyKey("idem-std", sequenceNumber, random);
            OrderCreateRequest payload = new OrderCreateRequest(
                    "cust-ord-std-" + (1000 + (Math.abs(sequenceNumber) % 900)),
                    CustomerTier.STANDARD,
                    null,
                    StoreFixtureConventions.DEFAULT_PAYMENT_TOKEN,
                    false,
                    List.of(new OrderItemRequest(sku, 1))
            );
            return new ScenarioRequest.OrderCreateScenarioRequest(branch(), idempotencyKey, payload);
        }
    },

    ORDER_CREATED_EXPEDITED_VIP(
            ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP,
            "Expedited VIP/Platinum checkout earning loyalty points with unique Idempotency-Key"
    ) {
        @Override
        public ScenarioRequest.OrderCreateScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.highStockSku(random);
            CustomerTier tier = random.nextBoolean() ? CustomerTier.VIP : CustomerTier.PLATINUM;
            String idempotencyKey = StoreFixtureConventions.freshIdempotencyKey("idem-vip", sequenceNumber, random);
            OrderCreateRequest payload = new OrderCreateRequest(
                    "cust-ord-vip-" + (100 + (Math.abs(sequenceNumber) % 500)),
                    tier,
                    null,
                    StoreFixtureConventions.DEFAULT_PAYMENT_TOKEN,
                    true,
                    List.of(new OrderItemRequest(sku, 1))
            );
            return new ScenarioRequest.OrderCreateScenarioRequest(branch(), idempotencyKey, payload);
        }
    },

    ORDER_IDEMPOTENT_REPLAY(
            ExecutionBranch.ORDER_IDEMPOTENT_REPLAY,
            "Order creation replaying a pre-seeded Idempotency-Key returning cached 200 OK"
    ) {
        @Override
        public ScenarioRequest.OrderCreateScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            return replayOrderRequest(StoreFixtureConventions.SEEDED_REPLAY_IDEMPOTENCY_KEY);
        }
    },

    ORDER_REJECTED_INSUFFICIENT_STOCK(
            ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
            "Order checkout rejected with 409 Conflict due to insufficient stock"
    ) {
        @Override
        public ScenarioRequest.OrderCreateScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String sku = StoreFixtureConventions.outOfStockSku(random);
            String idempotencyKey = StoreFixtureConventions.freshIdempotencyKey("idem-oos", sequenceNumber, random);
            OrderCreateRequest payload = new OrderCreateRequest(
                    "cust-ord-oos-" + (1000 + (Math.abs(sequenceNumber) % 900)),
                    CustomerTier.STANDARD,
                    null,
                    StoreFixtureConventions.DEFAULT_PAYMENT_TOKEN,
                    false,
                    List.of(new OrderItemRequest(sku, StoreFixtureConventions.EXCESSIVE_QUANTITY))
            );
            return new ScenarioRequest.OrderCreateScenarioRequest(branch(), idempotencyKey, payload);
        }
    },

    ORDER_VALIDATION_ERROR(
            ExecutionBranch.ORDER_VALIDATION_ERROR,
            "Malformed order checkout payload (blank customer/payment and invalid quantity) returning 400 Bad Request"
    ) {
        @Override
        public ScenarioRequest.OrderCreateScenarioRequest createRequest(RandomGenerator random, long sequenceNumber) {
            Objects.requireNonNull(random, "random");
            String idempotencyKey = StoreFixtureConventions.freshIdempotencyKey("idem-invalid", sequenceNumber, random);
            OrderCreateRequest payload = new OrderCreateRequest(
                    "",
                    CustomerTier.STANDARD,
                    null,
                    "",
                    false,
                    List.of(new OrderItemRequest(StoreFixtureConventions.DEFAULT_ACTIVE_SKU, 0))
            );
            return new ScenarioRequest.OrderCreateScenarioRequest(branch(), idempotencyKey, payload);
        }
    };

    private static final long DEFAULT_SEED = 0xA07CAC4EL;
    private static final Map<ExecutionBranch, BranchScenarioTemplate> BY_BRANCH = buildBranchIndex();

    private final ExecutionBranch branch;
    private final String description;

    BranchScenarioTemplate(ExecutionBranch branch, String description) {
        this.branch = Objects.requireNonNull(branch, "branch");
        this.description = Objects.requireNonNull(description, "description");
    }

    public ExecutionBranch branch() {
        return branch;
    }

    public BranchCategory category() {
        return branch.category();
    }

    public String description() {
        return description;
    }

    public abstract ScenarioRequest createRequest(RandomGenerator random, long sequenceNumber);

    public ScenarioRequest nextRequest(RandomGenerator random, long sequenceNumber) {
        return createRequest(random, sequenceNumber);
    }

    /**
     * Produces a deterministic canonical request for single-shot inspection or unit tests.
     */
    public ScenarioRequest defaultRequest() {
        return createRequest(new SplittableRandom(DEFAULT_SEED + ordinal()), 0L);
    }

    public static BranchScenarioTemplate forBranch(ExecutionBranch branch) {
        Objects.requireNonNull(branch, "branch");
        BranchScenarioTemplate template = BY_BRANCH.get(branch);
        if (template == null) {
            throw new IllegalStateException("No BranchScenarioTemplate registered for branch " + branch);
        }
        return template;
    }

    /**
     * Builds an idempotent-replay order scenario targeting a specific previously created or seeded key.
     */
    public static ScenarioRequest.OrderCreateScenarioRequest replayOrderRequest(String idempotencyKey) {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        if (idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
        OrderCreateRequest payload = new OrderCreateRequest(
                "cust-ord-seed-0001",
                CustomerTier.STANDARD,
                null,
                StoreFixtureConventions.DEFAULT_PAYMENT_TOKEN,
                false,
                List.of(new OrderItemRequest(StoreFixtureConventions.DEFAULT_ACTIVE_SKU, 1))
        );
        return new ScenarioRequest.OrderCreateScenarioRequest(
                ExecutionBranch.ORDER_IDEMPOTENT_REPLAY,
                idempotencyKey,
                payload
        );
    }

    /**
     * Builds a deterministic lookup scenario for a seeded order ID ({@code 200 OK}).
     */
    public static ScenarioRequest.OrderLookupScenarioRequest seededOrderLookupRequest(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return new ScenarioRequest.OrderLookupScenarioRequest(
                null,
                StoreFixtureConventions.seededOrderId(random),
                200
        );
    }

    /**
     * Builds a deterministic lookup scenario for a non-existent order ID ({@code 404 Not Found}).
     */
    public static ScenarioRequest.OrderLookupScenarioRequest missingOrderLookupRequest() {
        return new ScenarioRequest.OrderLookupScenarioRequest(
                null,
                StoreFixtureConventions.DEFAULT_MISSING_ORDER_ID,
                404
        );
    }

    private static Map<ExecutionBranch, BranchScenarioTemplate> buildBranchIndex() {
        EnumMap<ExecutionBranch, BranchScenarioTemplate> map = new EnumMap<>(ExecutionBranch.class);
        for (BranchScenarioTemplate template : values()) {
            BranchScenarioTemplate previous = map.put(template.branch(), template);
            if (previous != null) {
                throw new IllegalStateException("Duplicate BranchScenarioTemplate for " + template.branch());
            }
        }
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            if (!map.containsKey(branch)) {
                throw new IllegalStateException("Missing BranchScenarioTemplate for " + branch);
            }
        }
        return Collections.unmodifiableMap(map);
    }
}
