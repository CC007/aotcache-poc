package com.example.aotcache.client.workload;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * Canonical deterministic fixture conventions shared between {@code StoreDataSeeder} in {@code :store-app}
 * and scenario generation in {@code :store-client}.
 *
 * <p>Catalog SKU bands (250 seeded products {@code SKU-0001} .. {@code SKU-0250}):
 * <ul>
 *   <li>{@code SKU-0001} .. {@code SKU-0050}: Featured high-stock active SKUs (initial stock >= 5,000 units),
 *       safe for repeated benchmark &amp; property-test reservations and orders without stock exhaustion.</li>
 *   <li>{@code SKU-0051} .. {@code SKU-0200}: Standard in-stock active SKUs (initial stock >= 250 units).</li>
 *   <li>{@code SKU-0201} .. {@code SKU-0220}: Active low-stock SKUs ({@code 0 < available <= lowStockThreshold})
 *       triggering {@code INVENTORY_LOW_STOCK_ALERT}.</li>
 *   <li>{@code SKU-0221} .. {@code SKU-0230}: Scarce flash-sale SKUs (small positive stock, replenished or rotated,
 *       where requesting a larger quantity with {@code allowPartial=true} triggers {@code RESERVE_PARTIAL_ALLOWED},
 *       or requesting an excessive quantity such as {@link #EXCESSIVE_QUANTITY} on any active SKU also triggers
 *       partial/insufficient-stock branches).</li>
 *   <li>{@code SKU-0231} .. {@code SKU-0235}: Zero-stock SKUs ({@code available == 0}) triggering
 *       {@code RESERVE_OUT_OF_STOCK} and {@code ORDER_REJECTED_INSUFFICIENT_STOCK}.</li>
 *   <li>{@code SKU-0236} .. {@code SKU-0250}: Discontinued SKUs ({@code ProductStatus.DISCONTINUED}) with
 *       replacement SKU recommendations triggering {@code PRODUCT_DETAIL_DISCONTINUED}.</li>
 *   <li>{@code SKU-9901} .. {@code SKU-9999}: Unseeded / non-existent SKUs triggering {@code PRODUCT_NOT_FOUND}.</li>
 * </ul>
 */
public final class StoreFixtureConventions {

    public static final int TOTAL_SEEDED_PRODUCTS = 250;

    public static final int HIGH_STOCK_SKU_START = 1;
    public static final int HIGH_STOCK_SKU_END = 50;

    public static final int STANDARD_ACTIVE_SKU_START = 51;
    public static final int STANDARD_ACTIVE_SKU_END = 200;

    public static final int LOW_STOCK_SKU_START = 201;
    public static final int LOW_STOCK_SKU_END = 220;

    public static final int PARTIAL_STOCK_SKU_START = 221;
    public static final int PARTIAL_STOCK_SKU_END = 230;

    public static final int OUT_OF_STOCK_SKU_START = 231;
    public static final int OUT_OF_STOCK_SKU_END = 235;

    public static final int DISCONTINUED_SKU_START = 236;
    public static final int DISCONTINUED_SKU_END = 250;

    public static final int MISSING_SKU_START = 9901;
    public static final int MISSING_SKU_END = 9999;

    public static final String DEFAULT_ACTIVE_SKU = formatSku(1);
    public static final String DEFAULT_DISCONTINUED_SKU = formatSku(DISCONTINUED_SKU_START);
    public static final String DEFAULT_LOW_STOCK_SKU = formatSku(LOW_STOCK_SKU_START);
    public static final String DEFAULT_PARTIAL_STOCK_SKU = formatSku(PARTIAL_STOCK_SKU_START);
    public static final String DEFAULT_OUT_OF_STOCK_SKU = formatSku(OUT_OF_STOCK_SKU_START);
    public static final String DEFAULT_MISSING_SKU = formatSku(9999);

    /**
     * Quantity guaranteed to exceed seeded stock on any active SKU while remaining realistic for
     * partial-allocation ({@code allowPartial=true} on high-stock SKUs -> partial or bounded) or
     * insufficient-stock rollback ({@code ORDER_REJECTED_INSUFFICIENT_STOCK}).
     */
    public static final int EXCESSIVE_QUANTITY = 1_000_000;

    /**
     * Minimum line-item quantity triggering {@code QUOTE_BULK_DISCOUNT} in pricing quotes.
     */
    public static final int BULK_DISCOUNT_MIN_QUANTITY = 10;

    public static final List<String> CATEGORIES = List.of(
            "ELECTRONICS",
            "HOME",
            "APPAREL",
            "OUTDOORS",
            "GAMING"
    );

    public static final String VALID_PROMO_SAVE10 = "SAVE10";
    public static final String VALID_PROMO_FLASH20 = "FLASH20";
    public static final List<String> VALID_PROMO_CODES = List.of(VALID_PROMO_SAVE10, VALID_PROMO_FLASH20);

    public static final String EXPIRED_PROMO_CODE = "EXPIRED50";
    public static final String INVALID_PROMO_CODE = "INVALID99";
    public static final List<String> REJECTED_PROMO_CODES = List.of(EXPIRED_PROMO_CODE, INVALID_PROMO_CODE);

    public static final BigDecimal DEFAULT_FILTER_MIN_PRICE = new BigDecimal("15.00");
    public static final BigDecimal DEFAULT_FILTER_MAX_PRICE = new BigDecimal("250.00");

    public static final String DEFAULT_PAYMENT_TOKEN = "tok_visa_seeded_valid";

    /**
     * Pre-seeded idempotency key in {@code StoreDataSeeder} that guarantees {@code ORDER_IDEMPOTENT_REPLAY}
     * ({@code 200 OK}) even on the very first request after startup.
     */
    public static final String SEEDED_REPLAY_IDEMPOTENCY_KEY = "idem-seed-replay-0001";

    public static final int SEEDED_ORDER_COUNT = 10;
    public static final String DEFAULT_SEEDED_ORDER_ID = formatSeededOrderId(1);
    public static final String DEFAULT_MISSING_ORDER_ID = "ORD-MISSING-9999";

    private StoreFixtureConventions() {
    }

    public static String formatSku(int index) {
        if (index < 1 || index > 9999) {
            throw new IllegalArgumentException("SKU index must be between 1 and 9999: " + index);
        }
        return String.format("SKU-%04d", index);
    }

    public static String formatSeededOrderId(int index) {
        if (index < 1 || index > 9999) {
            throw new IllegalArgumentException("Seeded order index must be between 1 and 9999: " + index);
        }
        return String.format("ORD-SEED-%04d", index);
    }

    public static String highStockSku(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return skuInRange(random, HIGH_STOCK_SKU_START, HIGH_STOCK_SKU_END);
    }

    public static String activeCatalogSku(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return skuInRange(random, HIGH_STOCK_SKU_START, STANDARD_ACTIVE_SKU_END);
    }

    public static String lowStockSku(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return skuInRange(random, LOW_STOCK_SKU_START, LOW_STOCK_SKU_END);
    }

    public static String partialStockSku(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return skuInRange(random, PARTIAL_STOCK_SKU_START, PARTIAL_STOCK_SKU_END);
    }

    public static String outOfStockSku(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return skuInRange(random, OUT_OF_STOCK_SKU_START, OUT_OF_STOCK_SKU_END);
    }

    public static String discontinuedSku(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return skuInRange(random, DISCONTINUED_SKU_START, DISCONTINUED_SKU_END);
    }

    public static String missingSku(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return skuInRange(random, MISSING_SKU_START, MISSING_SKU_END);
    }

    public static String seededOrderId(RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        int idx = random.nextInt(1, SEEDED_ORDER_COUNT + 1);
        return formatSeededOrderId(idx);
    }

    public static String freshIdempotencyKey(String prefix, long sequenceNumber, RandomGenerator random) {
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(random, "random");
        long token = random.nextLong() & Long.MAX_VALUE;
        return prefix + "-seq-" + sequenceNumber + "-" + Long.toHexString(token);
    }

    private static String skuInRange(RandomGenerator random, int startInclusive, int endInclusive) {
        int index = random.nextInt(startInclusive, endInclusive + 1);
        return formatSku(index);
    }
}
