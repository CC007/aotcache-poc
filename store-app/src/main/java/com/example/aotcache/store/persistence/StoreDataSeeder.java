package com.example.aotcache.store.persistence;

import com.example.aotcache.store.config.DatabaseWriteCoordinator;
import com.example.aotcache.store.contract.ProductCategory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class StoreDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StoreDataSeeder.class);

    public static final int SEEDED_PRODUCT_COUNT = 250;
    public static final int PRODUCTS_PER_CATEGORY = 50;
    public static final int SEEDED_PROMO_COUNT = 5;
    public static final int SEEDED_BASELINE_ORDER_COUNT = 12;

    private static final String[] CATEGORY_PREFIXES = {
        "ELEC", "APPR", "HOME", "GAME", "OUTD"
    };

    private static final String[][] CATEGORY_ITEM_NAMES = {
        {"UltraWide Monitor", "ANC Headphones", "USB-C GaN Charger", "NVMe SSD Enclosure", "Smart Home Hub"},
        {"Merino Hoodie", "Trail Running Jacket", "Performance Chino", "Thermal Base Layer", "Waterproof Parka"},
        {"Espresso Grinder", "HEPA Air Purifier", "Cast Iron Dutch Oven", "Ergonomic Desk Lamp", "Memory Foam Pillow"},
        {"Mechanical Keyboard", "Wireless Gaming Mouse", "Low-Latency Controller", "RGB Headset Stand", "Capture Card 4K"},
        {"Carbon Trekking Poles", "Ultralight Tent", "Insulated Hydration Flask", "Solar Camp Lantern", "Packable Hammock"}
    };

    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final OrderRepository orderRepository;
    private final DatabaseWriteCoordinator writeCoordinator;
    private final TransactionTemplate transactionTemplate;

    public StoreDataSeeder(
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            OrderRepository orderRepository,
            DatabaseWriteCoordinator writeCoordinator,
            TransactionTemplate transactionTemplate
    ) {
        this.productRepository = productRepository;
        this.inventoryRepository = inventoryRepository;
        this.promoCodeRepository = promoCodeRepository;
        this.orderRepository = orderRepository;
        this.writeCoordinator = writeCoordinator;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        writeCoordinator.runWrite(() -> transactionTemplate.executeWithoutResult(status -> seedAll()));
    }

    private void seedAll() {
        if (productRepository.count() > 0) {
            return;
        }

        long nowEpochMs = System.currentTimeMillis();
        ProductCategory[] categories = ProductCategory.values();

        List<ProductEntity> products = new ArrayList<>(SEEDED_PRODUCT_COUNT);
        List<InventoryEntity> inventoryItems = new ArrayList<>(SEEDED_PRODUCT_COUNT);

        for (int catIdx = 0; catIdx < categories.length; catIdx++) {
            ProductCategory category = categories[catIdx];
            String prefix = CATEGORY_PREFIXES[catIdx];
            String[] itemNames = CATEGORY_ITEM_NAMES[catIdx];

            for (int i = 1; i <= PRODUCTS_PER_CATEGORY; i++) {
                String sku = "%s-%03d".formatted(prefix, i);
                String baseName = itemNames[(i - 1) % itemNames.length];
                String name = "%s Series %d".formatted(baseName, i);
                String description = "Flash-sale %s item %s built for high-demand retail workloads."
                        .formatted(category.name().toLowerCase(), sku);

                // Deterministic price spread between $14.99 and $689.99
                BigDecimal basePrice = BigDecimal.valueOf(14.99 + (catIdx * 17.50) + (i * 11.25))
                        .setScale(2, RoundingMode.HALF_UP);

                // Items 46..50 in each category are discontinued and point to active replacements 001 & 002
                boolean active = i <= 45;
                boolean featured = active && (i <= 8);
                int popularityScore = active ? (1000 - (catIdx * 25) - (i * 12)) : (100 - i);
                String replacementSkus = active
                        ? null
                        : "%s-001,%s-002".formatted(prefix, prefix);

                products.add(new ProductEntity(
                        sku,
                        name,
                        description,
                        category,
                        basePrice,
                        active,
                        featured,
                        popularityScore,
                        replacementSkus
                ));

                // Inventory distribution:
                // - discontinued (46..50): 0 stock
                // - zero-stock active items (43..45): 0 stock
                // - scarce / low-stock items (36..42): 3 stock (<= threshold 10)
                // - high-stock items (1..35): 80..250 stock (> threshold 10)
                int threshold = 10;
                int availableStock;
                int reservedStock;
                if (!active || i >= 43) {
                    availableStock = 0;
                    reservedStock = 0;
                } else if (i >= 36) {
                    availableStock = 3;
                    reservedStock = 2;
                } else {
                    availableStock = 80 + ((i * 5) % 175);
                    reservedStock = i % 7;
                }

                inventoryItems.add(new InventoryEntity(
                        sku,
                        availableStock,
                        reservedStock,
                        threshold,
                        nowEpochMs
                ));
            }
        }

        productRepository.saveAll(products);
        inventoryRepository.saveAll(inventoryItems);

        long futureExpiry = nowEpochMs + Duration.ofDays(90).toMillis();
        long pastExpiry = nowEpochMs - Duration.ofDays(30).toMillis();

        List<PromoCodeEntity> promos = List.of(
                new PromoCodeEntity("FLASH10", new BigDecimal("10.00"), new BigDecimal("50.00"), true, futureExpiry),
                new PromoCodeEntity("SUMMER20", new BigDecimal("20.00"), new BigDecimal("150.00"), true, futureExpiry),
                new PromoCodeEntity("MEGA25", new BigDecimal("25.00"), new BigDecimal("1000.00"), true, futureExpiry),
                new PromoCodeEntity("EXPIRED15", new BigDecimal("15.00"), new BigDecimal("25.00"), true, pastExpiry),
                new PromoCodeEntity("INACTIVE30", new BigDecimal("30.00"), new BigDecimal("50.00"), false, futureExpiry)
        );
        promoCodeRepository.saveAll(promos);

        List<OrderEntity> baselineOrders = new ArrayList<>(SEEDED_BASELINE_ORDER_COUNT);
        for (int n = 1; n <= SEEDED_BASELINE_ORDER_COUNT; n++) {
            ProductEntity product = products.get((n - 1) * 3);
            int qty = (n % 3) + 1;
            BigDecimal unitPrice = product.getPrice();
            BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
            boolean vip = (n % 4 == 0);
            BigDecimal discount = vip
                    ? subtotal.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            BigDecimal taxable = subtotal.subtract(discount);
            BigDecimal tax = taxable.multiply(new BigDecimal("0.08")).setScale(2, RoundingMode.HALF_UP);
            BigDecimal shipping = vip ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : new BigDecimal("7.99");
            BigDecimal total = taxable.add(tax).add(shipping).setScale(2, RoundingMode.HALF_UP);

            String orderId = "ORD-SEED-%04d".formatted(n);
            OrderEntity order = new OrderEntity(
                    orderId,
                    "seed-idem-%04d".formatted(n),
                    "cust-seed-%03d".formatted(n),
                    vip ? "VIP" : "STANDARD",
                    vip ? "PRIORITY_CONFIRMED" : "CONFIRMED",
                    vip,
                    vip ? total.intValue() * 2 : 0,
                    subtotal,
                    discount,
                    tax,
                    shipping,
                    total,
                    nowEpochMs - (n * 60_000L)
            );
            order.addLine(new OrderLineEntity(
                    orderId + "-L1",
                    1,
                    product.getSku(),
                    product.getName(),
                    qty,
                    unitPrice,
                    subtotal
            ));
            baselineOrders.add(order);
        }
        orderRepository.saveAll(baselineOrders);

        log.info("Seeded {} products, {} inventory items, {} promo codes, and {} baseline orders.",
                products.size(), inventoryItems.size(), promos.size(), baselineOrders.size());
    }
}
