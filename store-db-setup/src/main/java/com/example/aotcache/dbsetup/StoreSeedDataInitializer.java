package com.example.aotcache.dbsetup;

import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.store.domain.CustomerTier;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
import com.example.aotcache.store.domain.OrderStatus;
import com.example.aotcache.store.domain.OrderTotals;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spring Boot {@link ApplicationRunner} service that deterministically populates the store database
 * via {@code :store-persistence}'s Spring Data JPA {@code @Entity} and {@code @Repository} types.
 */
@Service
class StoreSeedDataInitializer implements ApplicationRunner {

    static final int TOTAL_PRODUCT_COUNT = 250;
    static final int FEATURED_PRODUCT_COUNT = 30;
    static final int SEED_PROMO_CODE_COUNT = 9;
    static final int SEED_ORDER_COUNT = 10;

    // Canonical fixture SKUs, promo codes, and idempotency key aligned with :store-client BranchScenarioTemplate
    static final String SEED_ACTIVE_SKU = "SKU-HOT-001";
    static final String SEED_SECONDARY_ACTIVE_SKU = "SKU-HOT-002";
    static final String SEED_DISCONTINUED_SKU = "SKU-DISC-001";
    static final String SEED_LOW_STOCK_SKU = "SKU-LOW-001";
    static final String SEED_SCARCE_RESERVE_SKU = "SKU-SCARCE-001";
    static final String SEED_OUT_OF_STOCK_SKU = "SKU-OOS-001";
    static final String SEED_VALID_PROMO_CODE = "FLASH10";
    static final String SEED_EXPIRED_PROMO_CODE = "EXPIRED99";
    static final String SEED_REPLAY_IDEMPOTENCY_KEY = "idem-seed-replay-001";
    static final String SEED_ORDER_ID = "ord-seed-001";
    static final String SEED_MISSING_ORDER_ID = "ord-missing-999";

    private static final int DISCONTINUED_START_INDEX = 201;
    private static final int DISCONTINUED_END_INDEX = 225;

    private static final Instant SEED_BASE_TIMESTAMP = Instant.parse("2025-01-15T12:00:00Z");
    private static final Instant ACTIVE_PROMO_START = Instant.parse("2024-01-01T00:00:00Z");
    private static final Instant ACTIVE_PROMO_EXPIRY = Instant.parse("2035-12-31T23:59:59Z");
    private static final Instant EXPIRED_PROMO_START = Instant.parse("2023-01-01T00:00:00Z");
    private static final Instant EXPIRED_PROMO_EXPIRY = Instant.parse("2023-12-31T23:59:59Z");

    private static final List<String> CATEGORIES = List.of(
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

    StoreSeedDataInitializer(
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            OrderRepository orderRepository) {
        this.productRepository = requireNonNull(productRepository, "productRepository");
        this.inventoryRepository = requireNonNull(inventoryRepository, "inventoryRepository");
        this.promoCodeRepository = requireNonNull(promoCodeRepository, "promoCodeRepository");
        this.orderRepository = requireNonNull(orderRepository, "orderRepository");
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        var productsBySku = buildDeterministicProducts();
        var inventoryItems = buildDeterministicInventory(productsBySku);
        var promoCodes = buildDeterministicPromoCodes();
        var seedOrders = buildDeterministicSeedOrders(productsBySku);

        productRepository.saveAll(productsBySku.values());
        inventoryRepository.saveAll(inventoryItems);
        promoCodeRepository.saveAll(promoCodes);
        orderRepository.saveAll(seedOrders);
    }

    static String skuForIndex(int index) {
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

    private static Map<String, ProductEntity> buildDeterministicProducts() {
        var products = new LinkedHashMap<String, ProductEntity>(TOTAL_PRODUCT_COUNT);
        for (var idx = 1; idx <= TOTAL_PRODUCT_COUNT; idx++) {
            var sku = skuForIndex(idx);
            // Keep SKU-HOT-001 and SKU-HOT-002 in ELECTRONICS so filtered catalog queries on ELECTRONICS always find hot items
            var category = (idx <= 2)
                    ? "ELECTRONICS"
                    : CATEGORIES.get((idx - 1) % CATEGORIES.size());
            var adjective = ADJECTIVES.get((idx - 1) % ADJECTIVES.size());
            var nouns = requireNonNull(CATEGORY_NOUNS.get(category));
            var noun = nouns.get(((idx - 1) / CATEGORIES.size()) % nouns.size());
            var name = adjective + " " + noun + " #" + idx;

            // Indices 201..225 (25 SKUs, including SKU-DISC-001 at 201) are DISCONTINUED with two active replacement SKUs
            var discontinued = idx >= DISCONTINUED_START_INDEX && idx <= DISCONTINUED_END_INDEX;
            var status = discontinued ? ProductStatus.DISCONTINUED : ProductStatus.ACTIVE;
            // Indices 1..30 (30 SKUs, including SKU-HOT-001 and SKU-HOT-002) are featured hot-list items
            var featured = !discontinued && idx <= FEATURED_PRODUCT_COUNT;

            List<String> replacementSkus;
            if (discontinued) {
                var primaryReplacementIdx = ((idx - DISCONTINUED_START_INDEX) % FEATURED_PRODUCT_COUNT) + 1;
                var secondaryReplacementIdx = ((idx - DISCONTINUED_START_INDEX + 8) % FEATURED_PRODUCT_COUNT) + 1;
                replacementSkus = List.of(
                        skuForIndex(primaryReplacementIdx),
                        skuForIndex(secondaryReplacementIdx));
            } else {
                replacementSkus = List.of();
            }

            // Deterministic unit prices spanning $14.99 .. $489.99; SKU-HOT-001=$79.99, SKU-HOT-002=$129.99
            BigDecimal unitPrice;
            if (idx == 1) {
                unitPrice = new BigDecimal("79.99");
            } else if (idx == 2) {
                unitPrice = new BigDecimal("129.99");
            } else {
                var priceCents = 1_499L + ((idx * 37L) % 475L) * 100L;
                unitPrice = BigDecimal.valueOf(priceCents, 2);
            }

            var weightGrams = 150L + ((idx * 125L) % 8_500L);
            var weightKg = BigDecimal.valueOf(weightGrams, 3);
            var popularityScore = featured
                    ? 1_000 - (idx * 10)
                    : Math.max(10, 700 - (idx * 2));

            var createdAt = SEED_BASE_TIMESTAMP.plusSeconds(idx * 60L);
            var description = discontinued
                    ? "Discontinued model " + sku + " in " + category + "; succeeded by " + String.join(", ", replacementSkus)
                    : "Deterministic retail catalog item " + sku + " in " + category + " (" + name + ")";

            products.put(sku, new ProductEntity(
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
                    createdAt));
        }
        return products;
    }

    private static List<InventoryItemEntity> buildDeterministicInventory(Map<String, ProductEntity> productsBySku) {
        var items = new ArrayList<InventoryItemEntity>(TOTAL_PRODUCT_COUNT);
        for (var idx = 1; idx <= TOTAL_PRODUCT_COUNT; idx++) {
            var sku = skuForIndex(idx);
            var product = requireNonNull(productsBySku.get(sku));
            var warehouse = WAREHOUSES.get((idx - 1) % WAREHOUSES.size());
            var updatedAt = product.getCreatedAt().plusSeconds(300L);

            int available;
            int reserved;
            int lowStockThreshold;

            if (idx == 1 || idx == 2) {
                // Primary hot active SKUs (SKU-HOT-001, SKU-HOT-002): deep stock for sustained reserve & checkout tests
                available = 100_000;
                reserved = idx;
                lowStockThreshold = 25;
            } else if (idx <= FEATURED_PRODUCT_COUNT) {
                // Remaining featured SKUs (indices 3..30): healthy stock well above threshold
                available = 500 + (idx * 15);
                reserved = idx % 7;
                lowStockThreshold = 25;
            } else if (idx <= 170) {
                // Standard active catalog SKUs (indices 31..170): ample stock (INVENTORY_IN_STOCK)
                available = 80 + ((idx * 11) % 320);
                reserved = idx % 5;
                lowStockThreshold = 15;
            } else if (idx == 171) {
                // Canonical low-stock alert SKU (SKU-LOW-001): available (6) <= lowStockThreshold (15)
                lowStockThreshold = 15;
                available = 6;
                reserved = 4;
            } else if (idx == 172) {
                // SKU-SCARCE-001: positive stock below 50 with lowStockThreshold=5 so a request for 50 with allowPartial=true
                // enters 0 < available < requested and rations MAX_PARTIAL_RESERVATION_UNITS per call across benchmark runs
                lowStockThreshold = 5;
                available = 49;
                reserved = 2;
            } else if (idx <= 190) {
                // Additional low-stock active SKUs (indices 173..190): positive stock <= threshold (INVENTORY_LOW_STOCK_ALERT)
                lowStockThreshold = 15;
                available = 1 + (idx % 10);
                reserved = 4;
            } else if (idx <= 200) {
                // Out-of-stock active SKUs (indices 191..200, including SKU-OOS-001 at 191): zero available stock (RESERVE_OUT_OF_STOCK / ORDER_REJECTED_INSUFFICIENT_STOCK)
                lowStockThreshold = 10;
                available = 0;
                reserved = 12;
            } else if (idx <= DISCONTINUED_END_INDEX) {
                // Discontinued SKUs (indices 201..225, including SKU-DISC-001): zero available inventory
                lowStockThreshold = 5;
                available = 0;
                reserved = 0;
            } else if (idx <= 235) {
                // Dedicated deep-capacity SKUs (SKU-0226..SKU-0235) with 100,000 units for sustained reserve/order runs
                lowStockThreshold = 50;
                available = 100_000;
                reserved = 0;
            } else if (idx <= 240) {
                // Dedicated ultra-capacity SKUs (SKU-0236..SKU-0240) with 1,000,000 units for heavy benchmark runs
                lowStockThreshold = 100;
                available = 1_000_000;
                reserved = 0;
            } else if (idx <= 242) {
                // Dedicated scarce partial-allocation SKUs (SKU-0241..SKU-0242) with small fixed positive stock
                lowStockThreshold = 10;
                available = 4;
                reserved = 1;
            } else if (idx <= 245) {
                // Dedicated sustained partial-allocation flash-pool SKUs (SKU-0243..SKU-0245) with 100,000 units:
                // requesting > 100,000 with allowPartial=true rations MAX_PARTIAL_RESERVATION_UNITS per call,
                // sustaining tens of thousands of consecutive RESERVE_PARTIAL_ALLOWED calls without depleting to 0.
                lowStockThreshold = 50;
                available = 100_000;
                reserved = 0;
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

    private static List<PromoCodeEntity> buildDeterministicPromoCodes() {
        return List.of(
                // Valid active percentage coupons (QUOTE_PROMO_APPLIED)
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
                // Valid flat-amount coupons & high-minimum spend coupon (exercises under-minimum QUOTE_PROMO_REJECTED)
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
                // Expired & deactivated coupons (QUOTE_PROMO_REJECTED)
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

    private static List<OrderEntity> buildDeterministicSeedOrders(Map<String, ProductEntity> productsBySku) {
        var orders = new ArrayList<OrderEntity>(SEED_ORDER_COUNT);
        var tiers = new CustomerTier[] {
            CustomerTier.STANDARD,
            CustomerTier.VIP,
            CustomerTier.PLATINUM
        };

        for (var i = 1; i <= SEED_ORDER_COUNT; i++) {
            // Order #1 ("ord-seed-001") uses SEED_REPLAY_IDEMPOTENCY_KEY ("idem-seed-replay-001")
            // with a pre-serialized OrderResponse payload to exercise ORDER_FOUND and ORDER_IDEMPOTENT_REPLAY
            var orderId = String.format("ord-seed-%03d", i);
            var customerId = (i == 1) ? "cust-ord-replay" : String.format("CUST-%04d", i);
            var tier = (i == 1) ? CustomerTier.STANDARD : tiers[(i - 1) % tiers.length];
            var expedited = tier.isVipOrHigher();
            var status = expedited ? OrderStatus.EXPEDITED_VIP : OrderStatus.CONFIRMED;
            var idempotencyKey = (i == 1)
                    ? SEED_REPLAY_IDEMPOTENCY_KEY
                    : String.format("seed-idem-%04d", i);
            var promoCode = (i % 3 == 0) ? SEED_VALID_PROMO_CODE : null;

            var firstProduct = requireNonNull(productsBySku.get(skuForIndex(i)));
            var secondProduct = requireNonNull(productsBySku.get(skuForIndex(i + 10)));

            var firstQty = (i == 1) ? 1 : ((i % 3) + 1);
            var secondQty = 1;

            var firstLineTotal = firstProduct.getUnitPrice()
                    .multiply(BigDecimal.valueOf(firstQty))
                    .setScale(2, RoundingMode.HALF_UP);
            var secondLineTotal = secondProduct.getUnitPrice()
                    .multiply(BigDecimal.valueOf(secondQty))
                    .setScale(2, RoundingMode.HALF_UP);

            var subtotal = (i == 1) ? firstLineTotal : firstLineTotal.add(secondLineTotal);
            var discountTotal = promoCode != null
                    ? subtotal.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP)
                    : new BigDecimal("0.00");
            var discountedSubtotal = subtotal.subtract(discountTotal);
            var taxAmount = discountedSubtotal
                    .multiply(new BigDecimal("0.08"))
                    .setScale(2, RoundingMode.HALF_UP);
            var shippingFee = expedited ? new BigDecimal("0.00") : new BigDecimal("7.99");
            var grandTotal = discountedSubtotal.add(taxAmount).add(shippingFee);
            var loyaltyPoints = expedited
                    ? discountedSubtotal.setScale(0, RoundingMode.DOWN).intValue() * 2
                    : discountedSubtotal.setScale(0, RoundingMode.DOWN).intValue();

            var createdAt = SEED_BASE_TIMESTAMP.plusSeconds(3_600L + (i * 120L));

            var items = new ArrayList<OrderItemEntity>(2);
            items.add(new OrderItemEntity(
                    deterministicUuid("order-item:" + orderId + ":1"),
                    firstProduct.getSku(),
                    firstProduct.getName(),
                    firstQty,
                    firstProduct.getUnitPrice(),
                    firstLineTotal));
            if (i > 1) {
                items.add(new OrderItemEntity(
                        deterministicUuid("order-item:" + orderId + ":2"),
                        secondProduct.getSku(),
                        secondProduct.getName(),
                        secondQty,
                        secondProduct.getUnitPrice(),
                        secondLineTotal));
            }

            var responseLines = items.stream()
                    .sorted(Comparator.comparing(OrderItemEntity::getSku))
                    .map(item -> new OrderLineResponse(
                            item.getSku(),
                            item.getProductName(),
                            item.getQuantity(),
                            item.getUnitPrice(),
                            item.getLineTotal()))
                    .toList();
            var cachedResponsePayload = serializeOrderReplayPayload(new OrderResponse(
                    orderId,
                    idempotencyKey,
                    true,
                    customerId,
                    toWireCustomerTier(tier),
                    toWireOrderStatus(status),
                    expedited,
                    loyaltyPoints,
                    responseLines,
                    subtotal,
                    discountTotal,
                    shippingFee,
                    taxAmount,
                    grandTotal,
                    createdAt));

            var totals = new OrderTotals(
                    subtotal,
                    discountTotal,
                    taxAmount,
                    shippingFee,
                    grandTotal);
            var order = new OrderEntity(
                    orderId,
                    customerId,
                    tier,
                    status,
                    expedited,
                    idempotencyKey,
                    promoCode,
                    totals,
                    loyaltyPoints,
                    cachedResponsePayload,
                    createdAt);
            for (var item : items) {
                order.addItem(item);
            }
            orders.add(order);
        }
        return orders;
    }

    private static com.example.aotcache.contract.CustomerTier toWireCustomerTier(CustomerTier tier) {
        return switch (tier) {
            case STANDARD -> com.example.aotcache.contract.CustomerTier.STANDARD;
            case VIP -> com.example.aotcache.contract.CustomerTier.VIP;
            case PLATINUM -> com.example.aotcache.contract.CustomerTier.PLATINUM;
        };
    }

    private static com.example.aotcache.contract.OrderStatus toWireOrderStatus(OrderStatus status) {
        return switch (status) {
            case CONFIRMED -> com.example.aotcache.contract.OrderStatus.CONFIRMED;
            case EXPEDITED_VIP -> com.example.aotcache.contract.OrderStatus.EXPEDITED_VIP;
            case REJECTED_OUT_OF_STOCK -> com.example.aotcache.contract.OrderStatus.REJECTED_OUT_OF_STOCK;
            case CANCELLED -> com.example.aotcache.contract.OrderStatus.CANCELLED;
        };
    }

    private static String serializeOrderReplayPayload(OrderResponse response) {
        try {
            return ContractJson.mapper().writeValueAsString(response);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize seed order replay payload for " + response.orderId(), ex);
        }
    }
}
