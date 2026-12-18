package com.example.aotcache.store.seed;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import static java.util.Objects.requireNonNull;

/**
 * Deterministically populates 250 retail products, 250 inventory items, promo codes, and seed
 * customer orders using database-portable JPA entities aligned with {@code BranchScenarioTemplate}
 * fixtures.
 *
 * <p>Does NOT implement {@code ApplicationRunner} or {@code CommandLineRunner}: normal {@code :store-app}
 * server startup performs zero database wiping or seeding so cold-start TTFR and AOTCache profiles
 * reflect pure production startup. Callers invoke {@link StoreDatabasePreparer} (or {@link #seedDatabase()})
 * before launching {@code :store-app}.
 */
@Component
public class StoreDataSeeder {

    private static final Logger log = LoggerFactory.getLogger(StoreDataSeeder.class);

    public static final int TOTAL_PRODUCT_COUNT = 250;
    public static final int FEATURED_PRODUCT_COUNT = 30;
    public static final int DISCONTINUED_START_INDEX = 201;
    public static final int DISCONTINUED_END_INDEX = 225;

    // Canonical fixture SKUs, promo codes, and idempotency key aligned with :store-client BranchScenarioTemplate
    public static final String SEED_ACTIVE_SKU = "SKU-HOT-001";
    public static final String SEED_SECONDARY_ACTIVE_SKU = "SKU-HOT-002";
    public static final String SEED_DISCONTINUED_SKU = "SKU-DISC-001";
    public static final String SEED_LOW_STOCK_SKU = "SKU-LOW-001";
    public static final String SEED_SCARCE_RESERVE_SKU = "SKU-SCARCE-001";
    public static final String SEED_OUT_OF_STOCK_SKU = "SKU-OOS-001";
    public static final String SEED_VALID_PROMO_CODE = "FLASH10";
    public static final String SEED_EXPIRED_PROMO_CODE = "EXPIRED99";
    public static final String SEED_REPLAY_IDEMPOTENCY_KEY = "idem-seed-replay-001";
    public static final String SEED_ORDER_ID = "ord-seed-001";
    public static final String SEED_MISSING_ORDER_ID = "ord-missing-999";

    public static final Instant SEED_BASE_TIMESTAMP = Instant.parse("2025-01-15T12:00:00Z");
    public static final Instant ACTIVE_PROMO_START = Instant.parse("2024-01-01T00:00:00Z");
    public static final Instant ACTIVE_PROMO_EXPIRY = Instant.parse("2035-12-31T23:59:59Z");
    public static final Instant EXPIRED_PROMO_START = Instant.parse("2023-01-01T00:00:00Z");
    public static final Instant EXPIRED_PROMO_EXPIRY = Instant.parse("2023-12-31T23:59:59Z");

    public static final List<String> CATEGORIES = List.of(
            "ELECTRONICS",
            "HOME_OFFICE",
            "APPAREL",
            "GAMING",
            "OUTDOORS",
            "KITCHEN",
            "FITNESS",
            "ACCESSORIES");

    private static final List<String> WAREHOUSES = List.of("WH-EAST", "WH-CENTRAL", "WH-WEST");

    private static final List<String> ADJECTIVES = List.of(
            "Apex", "Nova", "Pulse", "Vertex", "Horizon", "Titan", "Aero", "Vanguard", "Quantum", "Zenith");

    private static final Map<String, List<String>> CATEGORY_NOUNS = Map.of(
            "ELECTRONICS", List.of("Noise-Canceling Headphones", "4K Monitor", "USB-C Dock", "Portable SSD", "Smart Speaker"),
            "HOME_OFFICE", List.of("Ergonomic Chair", "Standing Desk", "LED Desk Lamp", "Monitor Arm", "Acoustic Panel"),
            "APPAREL", List.of("Performance Hoodie", "Merino Base Layer", "Weatherproof Jacket", "Running Shorts", "Tech Tee"),
            "GAMING", List.of("Mechanical Keyboard", "Wireless Gaming Mouse", "RGB Mousepad", "Streaming Mic", "Controller Pro"),
            "OUTDOORS", List.of("Insulated Bottle", "Ultralight Daypack", "Rechargeable Headlamp", "Camp Stove", "Trekking Poles"),
            "KITCHEN", List.of("Precision Kettle", "Burr Coffee Grinder", "Cast Iron Skillet", "Chef Knife", "Sous Vide Stick"),
            "FITNESS", List.of("Adjustable Kettlebell", "Foam Roller", "Resistance Band Kit", "Rowing Grips", "Speed Rope"),
            "ACCESSORIES", List.of("Travel Organizer", "MagSafe Charger", "Laptop Sleeve", "Braided Cable", "Key Tracker"));

    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final OrderRepository orderRepository;
    private final TransactionTemplate transactionTemplate;

    public StoreDataSeeder(
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            OrderRepository orderRepository,
            TransactionTemplate transactionTemplate) {
        this.productRepository = requireNonNull(productRepository, "productRepository");
        this.inventoryRepository = requireNonNull(inventoryRepository, "inventoryRepository");
        this.promoCodeRepository = requireNonNull(promoCodeRepository, "promoCodeRepository");
        this.orderRepository = requireNonNull(orderRepository, "orderRepository");
        this.transactionTemplate = requireNonNull(transactionTemplate, "transactionTemplate");
    }

    public void seedIfEmpty() {
        transactionTemplate.executeWithoutResult(status -> {
            long existingProducts = productRepository.count();
            if (existingProducts > 0) {
                log.info("Store database already contains {} products; skipping deterministic seed", existingProducts);
                return;
            }
            seedAllEntitiesInCurrentTransaction();
        });
    }

    public void resetAndSeed() {
        transactionTemplate.executeWithoutResult(status -> {
            orderRepository.deleteAll();
            promoCodeRepository.deleteAll();
            inventoryRepository.deleteAll();
            productRepository.deleteAll();
            orderRepository.flush();
            promoCodeRepository.flush();
            inventoryRepository.flush();
            productRepository.flush();
            seedAllEntitiesInCurrentTransaction();
        });
    }

    private void seedAllEntitiesInCurrentTransaction() {
        Map<String, ProductEntity> productsBySku = buildDeterministicProducts();
        productRepository.saveAll(productsBySku.values());

        List<InventoryItemEntity> inventoryItems = buildDeterministicInventory(productsBySku);
        inventoryRepository.saveAll(inventoryItems);

        List<PromoCodeEntity> promoCodes = buildDeterministicPromoCodes();
        promoCodeRepository.saveAll(promoCodes);

        List<OrderEntity> seedOrders = buildDeterministicSeedOrders(productsBySku);
        orderRepository.saveAll(seedOrders);

        log.info(
                "Seeded store database with {} products, {} inventory items, {} promo codes, and {} orders",
                productsBySku.size(),
                inventoryItems.size(),
                promoCodes.size(),
                seedOrders.size());
    }

    public static String skuForIndex(int index) {
        if (index < 1 || index > TOTAL_PRODUCT_COUNT) {
            throw new IllegalArgumentException("Product index out of range: " + index);
        }
        return switch (index) {
            case 1 -> SEED_ACTIVE_SKU;
            case 2 -> SEED_SECONDARY_ACTIVE_SKU;
            case 171 -> SEED_LOW_STOCK_SKU;
            case 172 -> SEED_SCARCE_RESERVE_SKU;
            case 191 -> SEED_OUT_OF_STOCK_SKU;
            case 201 -> SEED_DISCONTINUED_SKU;
            default -> String.format("SKU-%04d", index);
        };
    }

    static String deterministicUuid(String namespaceKey) {
        return UUID.nameUUIDFromBytes(namespaceKey.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private Map<String, ProductEntity> buildDeterministicProducts() {
        Map<String, ProductEntity> products = new LinkedHashMap<>(TOTAL_PRODUCT_COUNT);
        for (int idx = 1; idx <= TOTAL_PRODUCT_COUNT; idx++) {
            String sku = skuForIndex(idx);
            String category = (idx <= 2) ? "ELECTRONICS" : CATEGORIES.get((idx - 1) % CATEGORIES.size());
            String adjective = ADJECTIVES.get((idx - 1) % ADJECTIVES.size());
            List<String> nouns = CATEGORY_NOUNS.get(category);
            String noun = nouns.get(((idx - 1) / CATEGORIES.size()) % nouns.size());
            String name = adjective + " " + noun + " #" + idx;

            boolean discontinued = idx >= DISCONTINUED_START_INDEX && idx <= DISCONTINUED_END_INDEX;
            ProductStatus status = discontinued ? ProductStatus.DISCONTINUED : ProductStatus.ACTIVE;
            boolean featured = !discontinued && idx <= FEATURED_PRODUCT_COUNT;

            List<String> replacementSkus = List.of();
            if (discontinued) {
                int primaryReplacementIdx = ((idx - DISCONTINUED_START_INDEX) % FEATURED_PRODUCT_COUNT) + 1;
                int secondaryReplacementIdx = ((idx - DISCONTINUED_START_INDEX + 8) % FEATURED_PRODUCT_COUNT) + 1;
                replacementSkus = List.of(skuForIndex(primaryReplacementIdx), skuForIndex(secondaryReplacementIdx));
            }

            BigDecimal unitPrice;
            if (idx == 1) {
                unitPrice = new BigDecimal("79.99");
            } else if (idx == 2) {
                unitPrice = new BigDecimal("129.99");
            } else {
                // Deterministic prices spanning $14.99 up to $489.99 across categories.
                long priceCents = 1_499L + ((idx * 37L) % 475L) * 100L;
                unitPrice = BigDecimal.valueOf(priceCents, 2);
            }

            long weightGrams = 150L + ((idx * 125L) % 8_500L);
            BigDecimal weightKg = BigDecimal.valueOf(weightGrams, 3);
            int popularityScore = featured
                    ? 1_000 - (idx * 10)
                    : Math.max(10, 700 - (idx * 2));

            Instant createdAt = SEED_BASE_TIMESTAMP.plusSeconds(idx * 60L);
            String description = discontinued
                    ? "Discontinued model " + sku + " in " + category + "; succeeded by " + String.join(", ", replacementSkus)
                    : "Deterministic retail catalog item " + sku + " in " + category + " (" + name + ")";

            ProductEntity entity = new ProductEntity(
                    deterministicUuid("product:" + sku),
                    sku,
                    name,
                    category,
                    description,
                    unitPrice,
                    weightKg,
                    popularityScore,
                    featured,
                    status,
                    replacementSkus,
                    createdAt);
            products.put(sku, entity);
        }
        return products;
    }

    private List<InventoryItemEntity> buildDeterministicInventory(Map<String, ProductEntity> productsBySku) {
        List<InventoryItemEntity> items = new ArrayList<>(TOTAL_PRODUCT_COUNT);
        for (int idx = 1; idx <= TOTAL_PRODUCT_COUNT; idx++) {
            String sku = skuForIndex(idx);
            ProductEntity product = productsBySku.get(sku);
            String warehouse = WAREHOUSES.get((idx - 1) % WAREHOUSES.size());
            Instant updatedAt = product.getCreatedAt().plusSeconds(300L);

            int available;
            int reserved;
            int lowStockThreshold;

            if (idx == 1 || idx == 2) {
                // Primary hot active SKUs (SKU-HOT-001, SKU-HOT-002): deep stock for sustained reserve & checkout tests
                available = 100_000;
                reserved = idx;
                lowStockThreshold = 25;
            } else if (idx <= FEATURED_PRODUCT_COUNT) {
                // Featured hot items: deep stock for catalog & standard traffic
                available = 500 + (idx * 15);
                reserved = idx % 7;
                lowStockThreshold = 25;
            } else if (idx <= 170) {
                // Standard active catalog items: ample stock
                available = 80 + ((idx * 11) % 320);
                reserved = idx % 5;
                lowStockThreshold = 15;
            } else if (idx == 171) {
                // SKU-LOW-001: read-only low-stock alert SKU (available <= lowStockThreshold)
                lowStockThreshold = 15;
                available = 6;
                reserved = 4;
            } else if (idx == 172) {
                // SKU-SCARCE-001: positive stock below 50 for partial-allocation scenario
                lowStockThreshold = 25;
                available = 18;
                reserved = 2;
            } else if (idx <= 190) {
                // Low-stock alert active items (available > 0 && available <= lowStockThreshold)
                lowStockThreshold = 15;
                available = 1 + (idx % 10);
                reserved = 4;
            } else if (idx <= 200) {
                // Out-of-stock active items including SKU-OOS-001 (available == 0)
                lowStockThreshold = 10;
                available = 0;
                reserved = 12;
            } else if (idx <= DISCONTINUED_END_INDEX) {
                // Discontinued items including SKU-DISC-001: zero available stock
                lowStockThreshold = 5;
                available = 0;
                reserved = 0;
            } else if (idx <= 240) {
                // Dedicated deep-capacity SKUs (SKU-0226..SKU-0240) for sustained integration & perf reserve/order runs
                lowStockThreshold = 50;
                available = 100_000;
                reserved = 0;
            } else if (idx <= 245) {
                // Dedicated partial-allocation SKUs (SKU-0241..SKU-0245) with fixed small positive stock
                lowStockThreshold = 10;
                available = 4;
                reserved = 1;
            } else {
                // Dedicated zero-stock SKUs (SKU-0246..SKU-0250)
                lowStockThreshold = 10;
                available = 0;
                reserved = 0;
            }

            items.add(new InventoryItemEntity(
                    deterministicUuid("inventory:" + sku),
                    sku,
                    available,
                    reserved,
                    lowStockThreshold,
                    warehouse,
                    updatedAt));
        }
        return items;
    }

    private List<PromoCodeEntity> buildDeterministicPromoCodes() {
        return List.of(
                new PromoCodeEntity(
                        deterministicUuid("promo:" + SEED_VALID_PROMO_CODE),
                        SEED_VALID_PROMO_CODE,
                        "10% flash-sale discount on orders of $25.00 or more",
                        new BigDecimal("10.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("25.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        null,
                        12),
                new PromoCodeEntity(
                        deterministicUuid("promo:WELCOME10"),
                        "WELCOME10",
                        "10% off welcome promotion on orders of $25.00 or more",
                        new BigDecimal("10.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("25.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        null,
                        18),
                new PromoCodeEntity(
                        deterministicUuid("promo:FLASH15"),
                        "FLASH15",
                        "15% flash-sale discount on orders of $75.00 or more",
                        new BigDecimal("15.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("75.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        100_000,
                        48),
                new PromoCodeEntity(
                        deterministicUuid("promo:VIP25"),
                        "VIP25",
                        "25% loyalty promo on orders of $150.00 or more",
                        new BigDecimal("25.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("150.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        50_000,
                        19),
                new PromoCodeEntity(
                        deterministicUuid("promo:SAVE20"),
                        "SAVE20",
                        "Flat $20.00 off orders of $100.00 or more",
                        new BigDecimal("0.00"),
                        new BigDecimal("20.00"),
                        new BigDecimal("100.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        null,
                        7),
                new PromoCodeEntity(
                        deterministicUuid("promo:HIGHROLLER100"),
                        "HIGHROLLER100",
                        "Flat $100.00 off high-spend orders of $500.00 or more",
                        new BigDecimal("0.00"),
                        new BigDecimal("100.00"),
                        new BigDecimal("500.00"),
                        true,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        10_000,
                        3),
                new PromoCodeEntity(
                        deterministicUuid("promo:" + SEED_EXPIRED_PROMO_CODE),
                        SEED_EXPIRED_PROMO_CODE,
                        "Expired seasonal promotion",
                        new BigDecimal("20.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("20.00"),
                        true,
                        EXPIRED_PROMO_START,
                        EXPIRED_PROMO_EXPIRY,
                        1_000,
                        410),
                new PromoCodeEntity(
                        deterministicUuid("promo:EXPIRED20"),
                        "EXPIRED20",
                        "Expired 20% clearance coupon",
                        new BigDecimal("20.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("50.00"),
                        true,
                        EXPIRED_PROMO_START,
                        EXPIRED_PROMO_EXPIRY,
                        500,
                        500),
                new PromoCodeEntity(
                        deterministicUuid("promo:DISABLED30"),
                        "DISABLED30",
                        "Deactivated promotional campaign",
                        new BigDecimal("30.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("50.00"),
                        false,
                        ACTIVE_PROMO_START,
                        ACTIVE_PROMO_EXPIRY,
                        1_000,
                        0));
    }

    private List<OrderEntity> buildDeterministicSeedOrders(Map<String, ProductEntity> productsBySku) {
        List<OrderEntity> orders = new ArrayList<>(10);
        CustomerTier[] tiers = {
            CustomerTier.STANDARD,
            CustomerTier.VIP,
            CustomerTier.PLATINUM
        };

        for (int i = 1; i <= 10; i++) {
            String orderId = String.format("ord-seed-%03d", i);
            String customerId = (i == 1) ? "cust-ord-replay" : String.format("CUST-%04d", i);
            CustomerTier tier = (i == 1) ? CustomerTier.STANDARD : tiers[(i - 1) % tiers.length];
            boolean expedited = tier.isVipOrHigher();
            OrderStatus status = expedited ? OrderStatus.EXPEDITED_VIP : OrderStatus.CONFIRMED;
            String idempotencyKey = (i == 1) ? SEED_REPLAY_IDEMPOTENCY_KEY : String.format("seed-idem-%04d", i);
            String promoCode = (i % 3 == 0) ? SEED_VALID_PROMO_CODE : null;

            ProductEntity firstProduct = productsBySku.get(skuForIndex(i));
            ProductEntity secondProduct = productsBySku.get(skuForIndex(i + 10));

            int firstQty = (i == 1) ? 1 : ((i % 3) + 1);
            int secondQty = 1;

            BigDecimal firstLineTotal = firstProduct.getUnitPrice()
                    .multiply(BigDecimal.valueOf(firstQty))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal secondLineTotal = secondProduct.getUnitPrice()
                    .multiply(BigDecimal.valueOf(secondQty))
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal subtotal = (i == 1) ? firstLineTotal : firstLineTotal.add(secondLineTotal);
            BigDecimal discountTotal = promoCode != null
                    ? subtotal.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP)
                    : new BigDecimal("0.00");
            BigDecimal discountedSubtotal = subtotal.subtract(discountTotal);
            BigDecimal taxAmount = discountedSubtotal
                    .multiply(new BigDecimal("0.08"))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal shippingFee = expedited ? new BigDecimal("0.00") : new BigDecimal("7.99");
            BigDecimal grandTotal = discountedSubtotal.add(taxAmount).add(shippingFee);
            int loyaltyPoints = expedited
                    ? discountedSubtotal.setScale(0, RoundingMode.DOWN).intValue() * 2
                    : discountedSubtotal.setScale(0, RoundingMode.DOWN).intValue();

            Instant createdAt = SEED_BASE_TIMESTAMP.plusSeconds(3_600L + (i * 120L));

            OrderEntity order = new OrderEntity(
                    orderId,
                    customerId,
                    tier,
                    status,
                    expedited,
                    idempotencyKey,
                    promoCode,
                    subtotal,
                    discountTotal,
                    taxAmount,
                    shippingFee,
                    grandTotal,
                    loyaltyPoints,
                    null,
                    createdAt);

            order.addItem(new OrderItemEntity(
                    deterministicUuid("order-item:" + orderId + ":1"),
                    firstProduct.getSku(),
                    firstProduct.getName(),
                    firstQty,
                    firstProduct.getUnitPrice(),
                    firstLineTotal));
            if (i > 1) {
                order.addItem(new OrderItemEntity(
                        deterministicUuid("order-item:" + orderId + ":2"),
                        secondProduct.getSku(),
                        secondProduct.getName(),
                        secondQty,
                        secondProduct.getUnitPrice(),
                        secondLineTotal));
            }

            orders.add(order);
        }
        return orders;
    }
}
