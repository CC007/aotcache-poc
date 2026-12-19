package com.example.aotcache.store.support;

import static com.example.aotcache.store.domain.ProductStatus.ACTIVE;
import static com.example.aotcache.store.domain.ProductStatus.DISCONTINUED;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Self-contained deterministic JPA repository test-fixture seeder for {@code :store-app}'s isolated
 * in-memory H2 tests ({@code ddl-auto=create-drop}), keeping {@code :store-app} completely unaware
 * of {@code :store-db-setup}.
 */
public enum StoreTestFixtures {
    ; // no instance

    public static final int FEATURED_PRODUCT_COUNT = 30;

    public static final String SEED_ACTIVE_SKU = "SKU-HOT-001";
    public static final String SEED_SECONDARY_ACTIVE_SKU = "SKU-HOT-002";
    public static final String SEED_DISCONTINUED_SKU = "SKU-DISC-001";
    public static final String SEED_LOW_STOCK_SKU = "SKU-LOW-001";
    public static final String SEED_SCARCE_RESERVE_SKU = "SKU-SCARCE-001";
    public static final String SEED_OUT_OF_STOCK_SKU = "SKU-OOS-001";
    public static final String SEED_VALID_PROMO_CODE = "FLASH10";
    public static final String SEED_EXPIRED_PROMO_CODE = "EXPIRED99";

    public static final Instant SEED_TIMESTAMP = Instant.parse("2025-01-15T12:00:00Z");
    public static final Instant ACTIVE_PROMO_START = Instant.parse("2024-01-01T00:00:00Z");
    public static final Instant ACTIVE_PROMO_EXPIRY = Instant.parse("2035-12-31T23:59:59Z");
    public static final Instant EXPIRED_PROMO_START = Instant.parse("2023-01-01T00:00:00Z");
    public static final Instant EXPIRED_PROMO_EXPIRY = Instant.parse("2023-12-31T23:59:59Z");

    private static final List<String> CATEGORIES = List.of(
            "ELECTRONICS",
            "HOME_OFFICE",
            "APPAREL",
            "GAMING",
            "OUTDOORS",
            "KITCHEN",
            "FITNESS",
            "ACCESSORIES");

    public static void seedCatalogPricingAndInventory(
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository) {
        requireNonNull(productRepository, "productRepository");
        requireNonNull(inventoryRepository, "inventoryRepository");
        requireNonNull(promoCodeRepository, "promoCodeRepository");

        promoCodeRepository.deleteAllInBatch();
        inventoryRepository.deleteAllInBatch();
        productRepository.deleteAllInBatch();

        var products = new ArrayList<ProductEntity>();
        var inventoryItems = new ArrayList<InventoryItemEntity>();

        // 1..30: Featured active catalog products (including SKU-HOT-001, SKU-HOT-002, SKU-0003, SKU-0004, SKU-0009)
        for (var idx = 1; idx <= FEATURED_PRODUCT_COUNT; idx++) {
            var sku = switch (idx) {
                case 1 -> SEED_ACTIVE_SKU;
                case 2 -> SEED_SECONDARY_ACTIVE_SKU;
                default -> String.format("SKU-%04d", idx);
            };
            var category = idx <= 2 ? "ELECTRONICS" : CATEGORIES.get((idx - 1) % CATEGORIES.size());
            var unitPrice = switch (idx) {
                case 1 -> new BigDecimal("79.99");
                case 2 -> new BigDecimal("129.99");
                case 3 -> new BigDecimal("49.99");
                case 4 -> new BigDecimal("59.99");
                default -> BigDecimal.valueOf(2_499L + (idx * 700L), 2);
            };
            var popularityScore = 1_000 - (idx * 10);
            var createdAt = SEED_TIMESTAMP.plusSeconds(idx * 60L);

            products.add(new ProductEntity(
                    deterministicId("product:" + sku),
                    sku,
                    "Featured Product " + sku,
                    category,
                    "Active featured product " + sku,
                    unitPrice,
                    new BigDecimal("0.450"),
                    popularityScore,
                    true,
                    ACTIVE,
                    List.of(),
                    createdAt));

            var available = idx <= 2 ? 100_000 : (500 + idx * 15);
            inventoryItems.add(new InventoryItemEntity(
                    deterministicId("inventory:" + sku),
                    sku,
                    available,
                    idx % 5,
                    25,
                    "WH-EAST",
                    createdAt.plusSeconds(60)));
        }

        // Additional non-featured active products across categories/prices + specialized inventory fixtures
        addActiveProductWithInventory(
                products, inventoryItems, SEED_LOW_STOCK_SKU, "ELECTRONICS", new BigDecimal("89.99"), 650, 6, 4, 15);
        addActiveProductWithInventory(
                products, inventoryItems, "SKU-0175", "GAMING", new BigDecimal("64.99"), 620, 5, 2, 15);
        addActiveProductWithInventory(
                products, inventoryItems, SEED_SCARCE_RESERVE_SKU, "ELECTRONICS", new BigDecimal("119.99"), 610, 49, 2, 5);
        addActiveProductWithInventory(
                products, inventoryItems, SEED_OUT_OF_STOCK_SKU, "OUTDOORS", new BigDecimal("39.99"), 580, 0, 12, 10);
        addActiveProductWithInventory(
                products, inventoryItems, "SKU-0238", "ELECTRONICS", new BigDecimal("199.99"), 560, 1_000_000, 0, 100);
        addActiveProductWithInventory(
                products, inventoryItems, "SKU-0239", "HOME_OFFICE", new BigDecimal("249.99"), 555, 1_000_000, 0, 100);
        addActiveProductWithInventory(
                products, inventoryItems, "SKU-0240", "GAMING", new BigDecimal("149.99"), 550, 1_000_000, 0, 100);
        addActiveProductWithInventory(
                products, inventoryItems, "SKU-0241", "KITCHEN", new BigDecimal("44.99"), 540, 4, 1, 10);
        addActiveProductWithInventory(
                products, inventoryItems, "SKU-0242", "FITNESS", new BigDecimal("34.99"), 535, 4, 1, 10);
        addActiveProductWithInventory(
                products, inventoryItems, "SKU-0244", "ACCESSORIES", new BigDecimal("29.99"), 530, 100_000, 0, 50);
        addActiveProductWithInventory(
                products, inventoryItems, "SKU-0247", "APPAREL", new BigDecimal("54.99"), 520, 0, 5, 10);

        // Discontinued product with active replacement SKUs
        products.add(new ProductEntity(
                deterministicId("product:" + SEED_DISCONTINUED_SKU),
                SEED_DISCONTINUED_SKU,
                "Legacy Headphones Model",
                "ELECTRONICS",
                "Discontinued model succeeded by SKU-HOT-001 and SKU-0009",
                new BigDecimal("69.99"),
                new BigDecimal("0.320"),
                300,
                false,
                DISCONTINUED,
                List.of(SEED_ACTIVE_SKU, "SKU-0009"),
                SEED_TIMESTAMP));
        inventoryItems.add(new InventoryItemEntity(
                deterministicId("inventory:" + SEED_DISCONTINUED_SKU),
                SEED_DISCONTINUED_SKU,
                0,
                0,
                5,
                "WH-WEST",
                SEED_TIMESTAMP));

        productRepository.saveAllAndFlush(products);
        inventoryRepository.saveAllAndFlush(inventoryItems);

        var promos = List.of(
                new PromoCodeEntity(
                        deterministicId("promo:" + SEED_VALID_PROMO_CODE),
                        SEED_VALID_PROMO_CODE,
                        "10% off orders >= $25",
                        new BigDecimal("10.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("25.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        100_000,
                        0),
                new PromoCodeEntity(
                        deterministicId("promo:SAVE20"),
                        "SAVE20",
                        "$20 flat off orders >= $100",
                        new BigDecimal("0.00"),
                        new BigDecimal("20.00"),
                        new BigDecimal("100.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        50_000,
                        0),
                new PromoCodeEntity(
                        deterministicId("promo:HIGHROLLER100"),
                        "HIGHROLLER100",
                        "$100 off orders >= $500",
                        new BigDecimal("0.00"),
                        new BigDecimal("100.00"),
                        new BigDecimal("500.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        10_000,
                        0),
                new PromoCodeEntity(
                        deterministicId("promo:" + SEED_EXPIRED_PROMO_CODE),
                        SEED_EXPIRED_PROMO_CODE,
                        "Expired 2023 coupon",
                        new BigDecimal("20.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("20.00"),
                        true,
                        EXPIRED_PROMO_START,
                        EXPIRED_PROMO_EXPIRY,
                        1_000,
                        100),
                new PromoCodeEntity(
                        deterministicId("promo:EXPIRED20"),
                        "EXPIRED20",
                        "Expired seasonal coupon",
                        new BigDecimal("20.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("50.00"),
                        true,
                        EXPIRED_PROMO_START,
                        EXPIRED_PROMO_EXPIRY,
                        1_000,
                        50),
                new PromoCodeEntity(
                        deterministicId("promo:DISABLED30"),
                        "DISABLED30",
                        "Inactive coupon",
                        new BigDecimal("30.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("50.00"),
                        false,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        1_000,
                        0));
        promoCodeRepository.saveAllAndFlush(promos);
    }

    private static void addActiveProductWithInventory(
            List<ProductEntity> products,
            List<InventoryItemEntity> inventoryItems,
            String sku,
            String category,
            BigDecimal unitPrice,
            int popularityScore,
            int availableQuantity,
            int reservedQuantity,
            int lowStockThreshold) {
        products.add(new ProductEntity(
                deterministicId("product:" + sku),
                sku,
                "Active Item " + sku,
                category,
                "Deterministic active product " + sku,
                unitPrice,
                new BigDecimal("0.500"),
                popularityScore,
                false,
                ACTIVE,
                List.of(),
                SEED_TIMESTAMP));
        inventoryItems.add(new InventoryItemEntity(
                deterministicId("inventory:" + sku),
                sku,
                availableQuantity,
                reservedQuantity,
                lowStockThreshold,
                "WH-CENTRAL",
                SEED_TIMESTAMP));
    }

    private static String deterministicId(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
