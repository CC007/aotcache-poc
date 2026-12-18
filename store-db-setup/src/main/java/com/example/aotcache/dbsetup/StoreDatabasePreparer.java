package com.example.aotcache.dbsetup;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static java.util.Objects.requireNonNull;
import static java.util.function.Predicate.not;

/**
 * Standalone JDBC database cleaner, schema initializer, and deterministic fixture seeder.
 *
 * <p>Executes outside {@code :store-app} so file wiping, DDL initialization, and dataset population
 * never pollute {@code :store-app} startup TTFR or Java Leyden {@code AOTCache} training profiles.
 */
public enum StoreDatabasePreparer {
    ; // no instance

    public static final int TOTAL_PRODUCT_COUNT = 250;
    public static final int FEATURED_PRODUCT_COUNT = 30;
    public static final int DISCONTINUED_START_INDEX = 201;
    public static final int DISCONTINUED_END_INDEX = 225;
    public static final int SEED_PROMO_CODE_COUNT = 9;
    public static final int SEED_ORDER_COUNT = 10;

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

    private static final String INSERT_PRODUCT_SQL = """
            INSERT INTO products (
                id, sku, name, category, description, unit_price, weight_kg,
                popularity_score, featured, status, replacement_skus_csv, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_INVENTORY_SQL = """
            INSERT INTO inventory_items (
                id, sku, available_quantity, reserved_quantity,
                low_stock_threshold, warehouse_code, updated_at, version
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_PROMO_SQL = """
            INSERT INTO promo_codes (
                id, code, description, discount_percent, flat_discount_amount,
                minimum_spend, active, starts_at, expires_at, max_uses, current_uses
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_ORDER_SQL = """
            INSERT INTO orders (
                id, customer_id, customer_tier, status, expedited, idempotency_key,
                promo_code, subtotal, discount_total, tax_amount, shipping_fee,
                grand_total, loyalty_points_earned, cached_response_payload, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_ORDER_ITEM_SQL = """
            INSERT INTO order_items (
                id, order_id, sku, product_name, quantity, unit_price, line_total
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    /**
     * Wipes {@code dbDir} and prepares a clean file-backed H2 database at
     * {@code jdbc:h2:file:<dbDir>/retail;AUTO_SERVER=FALSE}.
     */
    public static void prepare(Path dbDir) {
        prepare(StoreDatabaseConfig.forH2Directory(dbDir));
    }

    /**
     * Wipes {@code config.dbDir()}, creates the relational schema, batch-inserts all deterministic
     * retail fixtures, commits the transaction, and closes all JDBC handles so file locks are released.
     */
    public static void prepare(StoreDatabaseConfig config) {
        requireNonNull(config, "config");
        cleanDatabaseDirectory(config.dbDir());
        loadJdbcDriver(config.driverClassName());

        boolean sqlite = config.isSqlite();
        try (Connection connection = openConnection(config)) {
            if (sqlite) {
                try (Statement pragmaStmt = connection.createStatement()) {
                    pragmaStmt.execute("PRAGMA foreign_keys = ON");
                }
            }
            connection.setAutoCommit(false);
            try {
                executeSchemaDdl(connection, sqlite);
                seedDeterministicDataset(connection, sqlite);
                connection.commit();
            } catch (SQLException | RuntimeException ex) {
                rollbackQuietly(connection, ex);
                throw ex;
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to prepare store database at " + config.jdbcUrl(), ex);
        }
    }

    /**
     * Deletes all files and nested directories inside {@code dbDir} while ensuring {@code dbDir}
     * itself exists afterward.
     */
    public static void cleanDatabaseDirectory(Path dbDir) {
        requireNonNull(dbDir, "dbDir");
        Path normalizedDir = dbDir.toAbsolutePath().normalize();
        try {
            if (Files.exists(normalizedDir)) {
                try (Stream<Path> walk = Files.walk(normalizedDir)) {
                    walk.sorted(Comparator.reverseOrder())
                            .filter(not(normalizedDir::equals))
                            .forEach(StoreDatabasePreparer::deleteOrFail);
                }
            }
            Files.createDirectories(normalizedDir);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to clean store database directory: " + normalizedDir, ex);
        }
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

    private static Connection openConnection(StoreDatabaseConfig config) throws SQLException {
        if (config.isSqlite() && config.username().isEmpty() && config.password().isEmpty()) {
            return DriverManager.getConnection(config.jdbcUrl());
        }
        return DriverManager.getConnection(config.jdbcUrl(), config.username(), config.password());
    }

    private static void loadJdbcDriver(String driverClassName) {
        try {
            Class.forName(driverClassName);
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("JDBC driver not found on classpath: " + driverClassName, ex);
        }
    }

    private static void executeSchemaDdl(Connection connection, boolean sqlite) throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            for (String ddl : StoreSchemaSql.createSchemaStatements(sqlite)) {
                stmt.execute(ddl);
            }
        }
    }

    private static void seedDeterministicDataset(Connection connection, boolean sqlite) throws SQLException {
        Map<String, SeedProduct> productsBySku = buildDeterministicProducts();
        List<SeedInventoryItem> inventoryItems = buildDeterministicInventory(productsBySku);
        List<SeedPromoCode> promoCodes = buildDeterministicPromoCodes();
        List<SeedOrder> seedOrders = buildDeterministicSeedOrders(productsBySku);

        insertProducts(connection, productsBySku.values(), sqlite);
        insertInventoryItems(connection, inventoryItems, sqlite);
        insertPromoCodes(connection, promoCodes, sqlite);
        insertOrdersAndItems(connection, seedOrders, sqlite);
    }

    private static void insertProducts(
            Connection connection,
            Iterable<SeedProduct> products,
            boolean sqlite) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(INSERT_PRODUCT_SQL)) {
            for (SeedProduct product : products) {
                ps.setString(1, product.id());
                ps.setString(2, product.sku());
                ps.setString(3, product.name());
                ps.setString(4, product.category());
                ps.setString(5, product.description());
                ps.setBigDecimal(6, product.unitPrice());
                ps.setBigDecimal(7, product.weightKg());
                ps.setInt(8, product.popularityScore());
                ps.setBoolean(9, product.featured());
                ps.setString(10, product.status().name());
                ps.setString(11, product.replacementSkusCsv());
                bindInstant(ps, 12, product.createdAt(), sqlite);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void insertInventoryItems(
            Connection connection,
            List<SeedInventoryItem> items,
            boolean sqlite) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(INSERT_INVENTORY_SQL)) {
            for (SeedInventoryItem item : items) {
                ps.setString(1, item.id());
                ps.setString(2, item.sku());
                ps.setInt(3, item.availableQuantity());
                ps.setInt(4, item.reservedQuantity());
                ps.setInt(5, item.lowStockThreshold());
                ps.setString(6, item.warehouseCode());
                bindInstant(ps, 7, item.updatedAt(), sqlite);
                ps.setLong(8, 0L);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void insertPromoCodes(
            Connection connection,
            List<SeedPromoCode> promoCodes,
            boolean sqlite) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(INSERT_PROMO_SQL)) {
            for (SeedPromoCode promo : promoCodes) {
                ps.setString(1, promo.id());
                ps.setString(2, promo.code());
                ps.setString(3, promo.description());
                ps.setBigDecimal(4, promo.discountPercent());
                ps.setBigDecimal(5, promo.flatDiscountAmount());
                ps.setBigDecimal(6, promo.minimumSpend());
                ps.setBoolean(7, promo.active());
                bindInstant(ps, 8, promo.startsAt(), sqlite);
                bindInstant(ps, 9, promo.expiresAt(), sqlite);
                if (promo.maxUses() != null) {
                    ps.setInt(10, promo.maxUses());
                } else {
                    ps.setNull(10, Types.INTEGER);
                }
                ps.setInt(11, promo.currentUses());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void insertOrdersAndItems(
            Connection connection,
            List<SeedOrder> orders,
            boolean sqlite) throws SQLException {
        try (PreparedStatement orderPs = connection.prepareStatement(INSERT_ORDER_SQL);
                PreparedStatement itemPs = connection.prepareStatement(INSERT_ORDER_ITEM_SQL)) {
            for (SeedOrder order : orders) {
                orderPs.setString(1, order.id());
                orderPs.setString(2, order.customerId());
                orderPs.setString(3, order.customerTier().name());
                orderPs.setString(4, order.status().name());
                orderPs.setBoolean(5, order.expedited());
                orderPs.setString(6, order.idempotencyKey());
                orderPs.setString(7, order.promoCode());
                orderPs.setBigDecimal(8, order.subtotal());
                orderPs.setBigDecimal(9, order.discountTotal());
                orderPs.setBigDecimal(10, order.taxAmount());
                orderPs.setBigDecimal(11, order.shippingFee());
                orderPs.setBigDecimal(12, order.grandTotal());
                orderPs.setInt(13, order.loyaltyPointsEarned());
                orderPs.setString(14, order.cachedResponsePayload());
                bindInstant(orderPs, 15, order.createdAt(), sqlite);
                orderPs.addBatch();

                for (SeedOrderItem item : order.items()) {
                    itemPs.setString(1, item.id());
                    itemPs.setString(2, order.id());
                    itemPs.setString(3, item.sku());
                    itemPs.setString(4, item.productName());
                    itemPs.setInt(5, item.quantity());
                    itemPs.setBigDecimal(6, item.unitPrice());
                    itemPs.setBigDecimal(7, item.lineTotal());
                    itemPs.addBatch();
                }
            }
            orderPs.executeBatch();
            itemPs.executeBatch();
        }
    }

    private static void bindInstant(
            PreparedStatement ps,
            int parameterIndex,
            Instant instant,
            boolean sqlite) throws SQLException {
        if (sqlite) {
            ps.setTimestamp(parameterIndex, Timestamp.from(instant));
        } else {
            ps.setObject(parameterIndex, OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
        }
    }

    private static Map<String, SeedProduct> buildDeterministicProducts() {
        Map<String, SeedProduct> products = new LinkedHashMap<>(TOTAL_PRODUCT_COUNT);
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
            String replacementSkusCsv = replacementSkus.isEmpty() ? null : String.join(",", replacementSkus);

            products.put(sku, new SeedProduct(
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
                    replacementSkusCsv,
                    createdAt));
        }
        return products;
    }

    private static List<SeedInventoryItem> buildDeterministicInventory(Map<String, SeedProduct> productsBySku) {
        List<SeedInventoryItem> items = new ArrayList<>(TOTAL_PRODUCT_COUNT);
        for (int idx = 1; idx <= TOTAL_PRODUCT_COUNT; idx++) {
            String sku = skuForIndex(idx);
            SeedProduct product = productsBySku.get(sku);
            String warehouse = WAREHOUSES.get((idx - 1) % WAREHOUSES.size());
            Instant updatedAt = product.createdAt().plusSeconds(300L);

            int available;
            int reserved;
            int lowStockThreshold;

            if (idx == 1 || idx == 2) {
                available = 100_000;
                reserved = idx;
                lowStockThreshold = 25;
            } else if (idx <= FEATURED_PRODUCT_COUNT) {
                available = 500 + (idx * 15);
                reserved = idx % 7;
                lowStockThreshold = 25;
            } else if (idx <= 170) {
                available = 80 + ((idx * 11) % 320);
                reserved = idx % 5;
                lowStockThreshold = 15;
            } else if (idx == 171) {
                lowStockThreshold = 15;
                available = 6;
                reserved = 4;
            } else if (idx == 172) {
                lowStockThreshold = 25;
                available = 18;
                reserved = 2;
            } else if (idx <= 190) {
                lowStockThreshold = 15;
                available = 1 + (idx % 10);
                reserved = 4;
            } else if (idx <= 200) {
                lowStockThreshold = 10;
                available = 0;
                reserved = 12;
            } else if (idx <= DISCONTINUED_END_INDEX) {
                lowStockThreshold = 5;
                available = 0;
                reserved = 0;
            } else if (idx <= 240) {
                lowStockThreshold = 50;
                available = 100_000;
                reserved = 0;
            } else if (idx <= 245) {
                lowStockThreshold = 10;
                available = 4;
                reserved = 1;
            } else {
                lowStockThreshold = 10;
                available = 0;
                reserved = 0;
            }

            items.add(new SeedInventoryItem(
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

    private static List<SeedPromoCode> buildDeterministicPromoCodes() {
        return List.of(
                new SeedPromoCode(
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
                new SeedPromoCode(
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
                new SeedPromoCode(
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
                new SeedPromoCode(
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
                new SeedPromoCode(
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
                new SeedPromoCode(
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
                new SeedPromoCode(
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
                new SeedPromoCode(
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
                new SeedPromoCode(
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

    private static List<SeedOrder> buildDeterministicSeedOrders(Map<String, SeedProduct> productsBySku) {
        List<SeedOrder> orders = new ArrayList<>(SEED_ORDER_COUNT);
        CustomerTier[] tiers = {
            CustomerTier.STANDARD,
            CustomerTier.VIP,
            CustomerTier.PLATINUM
        };

        for (int i = 1; i <= SEED_ORDER_COUNT; i++) {
            String orderId = String.format("ord-seed-%03d", i);
            String customerId = (i == 1) ? "cust-ord-replay" : String.format("CUST-%04d", i);
            CustomerTier tier = (i == 1) ? CustomerTier.STANDARD : tiers[(i - 1) % tiers.length];
            boolean expedited = tier.isVipOrHigher();
            OrderStatus status = expedited ? OrderStatus.EXPEDITED_VIP : OrderStatus.CONFIRMED;
            String idempotencyKey = (i == 1) ? SEED_REPLAY_IDEMPOTENCY_KEY : String.format("seed-idem-%04d", i);
            String promoCode = (i % 3 == 0) ? SEED_VALID_PROMO_CODE : null;

            SeedProduct firstProduct = productsBySku.get(skuForIndex(i));
            SeedProduct secondProduct = productsBySku.get(skuForIndex(i + 10));

            int firstQty = (i == 1) ? 1 : ((i % 3) + 1);
            int secondQty = 1;

            BigDecimal firstLineTotal = firstProduct.unitPrice()
                    .multiply(BigDecimal.valueOf(firstQty))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal secondLineTotal = secondProduct.unitPrice()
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

            List<SeedOrderItem> items = new ArrayList<>(2);
            items.add(new SeedOrderItem(
                    deterministicUuid("order-item:" + orderId + ":1"),
                    firstProduct.sku(),
                    firstProduct.name(),
                    firstQty,
                    firstProduct.unitPrice(),
                    firstLineTotal));
            if (i > 1) {
                items.add(new SeedOrderItem(
                        deterministicUuid("order-item:" + orderId + ":2"),
                        secondProduct.sku(),
                        secondProduct.name(),
                        secondQty,
                        secondProduct.unitPrice(),
                        secondLineTotal));
            }

            List<OrderLineResponse> responseLines = items.stream()
                    .sorted(Comparator.comparing(SeedOrderItem::sku))
                    .map(item -> new OrderLineResponse(
                            item.sku(),
                            item.productName(),
                            item.quantity(),
                            item.unitPrice(),
                            item.lineTotal()))
                    .toList();
            String cachedResponsePayload = serializeOrderReplayPayload(new OrderResponse(
                    orderId,
                    idempotencyKey,
                    true,
                    customerId,
                    tier,
                    status,
                    expedited,
                    loyaltyPoints,
                    responseLines,
                    subtotal,
                    discountTotal,
                    shippingFee,
                    taxAmount,
                    grandTotal,
                    createdAt));

            orders.add(new SeedOrder(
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
                    cachedResponsePayload,
                    createdAt,
                    items));
        }
        return orders;
    }

    private static String serializeOrderReplayPayload(OrderResponse response) {
        try {
            return ContractJson.mapper().writeValueAsString(response);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize seed order replay payload for " + response.orderId(), ex);
        }
    }

    private static void rollbackQuietly(Connection connection, Throwable primary) {
        try {
            connection.rollback();
        } catch (SQLException rollbackEx) {
            primary.addSuppressed(rollbackEx);
        }
    }

    private static void deleteOrFail(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to delete stale database file: " + path, ex);
        }
    }

    private record SeedProduct(
            String id,
            String sku,
            String name,
            String category,
            String description,
            BigDecimal unitPrice,
            BigDecimal weightKg,
            int popularityScore,
            boolean featured,
            ProductStatus status,
            String replacementSkusCsv,
            Instant createdAt) {
    }

    private record SeedInventoryItem(
            String id,
            String sku,
            int availableQuantity,
            int reservedQuantity,
            int lowStockThreshold,
            String warehouseCode,
            Instant updatedAt) {
    }

    private record SeedPromoCode(
            String id,
            String code,
            String description,
            BigDecimal discountPercent,
            BigDecimal flatDiscountAmount,
            BigDecimal minimumSpend,
            boolean active,
            Instant startsAt,
            Instant expiresAt,
            Integer maxUses,
            int currentUses) {
    }

    private record SeedOrder(
            String id,
            String customerId,
            CustomerTier customerTier,
            OrderStatus status,
            boolean expedited,
            String idempotencyKey,
            String promoCode,
            BigDecimal subtotal,
            BigDecimal discountTotal,
            BigDecimal taxAmount,
            BigDecimal shippingFee,
            BigDecimal grandTotal,
            int loyaltyPointsEarned,
            String cachedResponsePayload,
            Instant createdAt,
            List<SeedOrderItem> items) {
    }

    private record SeedOrderItem(
            String id,
            String sku,
            String productName,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal) {
    }
}
