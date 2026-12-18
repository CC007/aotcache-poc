package com.example.aotcache.dbsetup;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreDatabasePreparerTest {

    @Test
    void wipesStaleFilesSeedsDeterministicDatasetOnH2AndReleasesFileLocks(@TempDir Path tempDir) throws Exception {
        Path staleDbFile = tempDir.resolve("retail.mv.db");
        Files.writeString(staleDbFile, "CORRUPTED_PRE_EXISTING_H2_DATA", StandardCharsets.UTF_8);
        Path nestedDir = Files.createDirectories(tempDir.resolve("stale-subdir"));
        Path staleMarker = nestedDir.resolve("leftover.trace.db");
        Files.writeString(staleMarker, "STALE_MARKER", StandardCharsets.UTF_8);

        StoreDatabasePreparer.prepare(tempDir);

        assertThat(Files.exists(staleMarker)).isFalse();
        assertThat(Files.exists(nestedDir)).isFalse();
        assertThat(Files.exists(staleDbFile)).isTrue();
        assertThat(Files.size(staleDbFile)).isGreaterThan(4_096L);

        try (Stream<Path> entries = Files.list(tempDir)) {
            List<String> fileNames = entries.map(p -> p.getFileName().toString()).toList();
            assertThat(fileNames).containsExactly("retail.mv.db");
        }

        StoreDatabaseConfig config = StoreDatabaseConfig.forH2Directory(tempDir);
        // Immediate reopen with AUTO_SERVER=FALSE proves all JDBC connections and H2 file locks were closed.
        try (Connection conn = DriverManager.getConnection(config.jdbcUrl(), config.username(), config.password())) {
            assertRelationalSchemaPresent(conn);
            assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void repeatedPrepareCallsAreIdempotentAndDiscardMutations(@TempDir Path tempDir) throws Exception {
        StoreDatabaseConfig config = StoreDatabaseConfig.forH2Directory(tempDir);
        StoreDatabasePreparer.prepare(config);

        try (Connection conn = DriverManager.getConnection(config.jdbcUrl(), config.username(), config.password());
                Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE inventory_items SET available_quantity = 0, version = 7 WHERE sku = 'SKU-HOT-001'");
            stmt.executeUpdate("DELETE FROM order_items");
            stmt.executeUpdate("DELETE FROM orders");
        }

        StoreDatabasePreparer.prepare(config);

        try (Connection conn = DriverManager.getConnection(config.jdbcUrl(), config.username(), config.password())) {
            assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void preparesPortableSqliteDatabaseWithIdenticalDeterministicFixtures(@TempDir Path tempDir) throws Exception {
        Path sqliteFile = tempDir.resolve("retail.sqlite");
        Files.writeString(sqliteFile, "INVALID_SQLITE_PLACEHOLDER", StandardCharsets.UTF_8);

        StoreDatabaseConfig sqliteConfig = StoreDatabaseConfig.forSqliteFile(tempDir, sqliteFile);
        StoreDatabasePreparer.prepare(sqliteConfig);

        assertThat(Files.exists(sqliteFile)).isTrue();
        assertThat(Files.size(sqliteFile)).isGreaterThan(4_096L);

        try (Connection conn = DriverManager.getConnection(sqliteConfig.jdbcUrl())) {
            assertRelationalSchemaPresent(conn);
            assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void skuForIndexValidatesBoundsAndMapsCanonicalFixtureSkus() {
        assertThat(StoreDatabasePreparer.skuForIndex(1)).isEqualTo("SKU-HOT-001");
        assertThat(StoreDatabasePreparer.skuForIndex(2)).isEqualTo("SKU-HOT-002");
        assertThat(StoreDatabasePreparer.skuForIndex(3)).isEqualTo("SKU-0003");
        assertThat(StoreDatabasePreparer.skuForIndex(171)).isEqualTo("SKU-LOW-001");
        assertThat(StoreDatabasePreparer.skuForIndex(172)).isEqualTo("SKU-SCARCE-001");
        assertThat(StoreDatabasePreparer.skuForIndex(191)).isEqualTo("SKU-OOS-001");
        assertThat(StoreDatabasePreparer.skuForIndex(201)).isEqualTo("SKU-DISC-001");
        assertThat(StoreDatabasePreparer.skuForIndex(250)).isEqualTo("SKU-0250");

        assertThatThrownBy(() -> StoreDatabasePreparer.skuForIndex(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StoreDatabasePreparer.skuForIndex(251))
                .isInstanceOf(IllegalArgumentException.class);
    }

    static void assertRelationalSchemaPresent(Connection conn) throws SQLException {
        DatabaseMetaData metaData = conn.getMetaData();
        Set<String> tables = new HashSet<>();
        try (ResultSet rs = metaData.getTables(null, null, "%", new String[] {"TABLE"})) {
            while (rs.next()) {
                tables.add(rs.getString("TABLE_NAME").toLowerCase(Locale.ROOT));
            }
        }
        assertThat(tables).contains(
                "products",
                "inventory_items",
                "promo_codes",
                "orders",
                "order_items");

        assertTableColumns(metaData, "products", Set.of(
                "id", "sku", "name", "category", "description", "unit_price",
                "weight_kg", "popularity_score", "featured", "status",
                "replacement_skus_csv", "created_at"));
        assertTableColumns(metaData, "inventory_items", Set.of(
                "id", "sku", "available_quantity", "reserved_quantity",
                "low_stock_threshold", "warehouse_code", "updated_at", "version"));
        assertTableColumns(metaData, "promo_codes", Set.of(
                "id", "code", "description", "discount_percent", "flat_discount_amount",
                "minimum_spend", "active", "starts_at", "expires_at", "max_uses", "current_uses"));
        assertTableColumns(metaData, "orders", Set.of(
                "id", "customer_id", "customer_tier", "status", "expedited",
                "idempotency_key", "promo_code", "subtotal", "discount_total",
                "tax_amount", "shipping_fee", "grand_total", "loyalty_points_earned",
                "cached_response_payload", "created_at"));
        assertTableColumns(metaData, "order_items", Set.of(
                "id", "order_id", "sku", "product_name", "quantity", "unit_price", "line_total"));
    }

    private static void assertTableColumns(
            DatabaseMetaData metaData,
            String tableName,
            Set<String> expectedColumns) throws SQLException {
        Set<String> actualColumns = new HashSet<>();
        for (String pattern : List.of(tableName, tableName.toUpperCase(Locale.ROOT))) {
            try (ResultSet rs = metaData.getColumns(null, null, pattern, "%")) {
                while (rs.next()) {
                    actualColumns.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
                }
            }
        }
        assertThat(actualColumns).containsAll(expectedColumns);
    }

    static void assertDeterministicFixtureContents(Connection conn) throws SQLException {
        // 1. Products
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM products"))
                .isEqualTo(StoreDatabasePreparer.TOTAL_PRODUCT_COUNT);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM products WHERE featured = TRUE AND status = 'ACTIVE'"))
                .isEqualTo(StoreDatabasePreparer.FEATURED_PRODUCT_COUNT);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM products WHERE status = 'DISCONTINUED'"))
                .isEqualTo(25L);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM products WHERE status = 'ACTIVE'"))
                .isEqualTo(225L);

        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT name, category, unit_price, featured, status, replacement_skus_csv FROM products WHERE sku = ?")) {
            ps.setString(1, StoreDatabasePreparer.SEED_ACTIVE_SKU);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("name")).isEqualTo("Apex Noise-Canceling Headphones #1");
                assertThat(rs.getString("category")).isEqualTo("ELECTRONICS");
                assertThat(rs.getBigDecimal("unit_price")).isEqualByComparingTo(new BigDecimal("79.99"));
                assertThat(rs.getBoolean("featured")).isTrue();
                assertThat(ProductStatus.fromString(rs.getString("status"))).isEqualTo(ProductStatus.ACTIVE);
                assertThat(rs.getString("replacement_skus_csv")).isNull();
            }

            ps.setString(1, StoreDatabasePreparer.SEED_DISCONTINUED_SKU);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(ProductStatus.fromString(rs.getString("status"))).isEqualTo(ProductStatus.DISCONTINUED);
                assertThat(rs.getBoolean("featured")).isFalse();
                assertThat(rs.getString("replacement_skus_csv")).isEqualTo("SKU-HOT-001,SKU-0009");
            }
        }

        // 2. Inventory items
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM inventory_items"))
                .isEqualTo(StoreDatabasePreparer.TOTAL_PRODUCT_COUNT);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM inventory_items WHERE available_quantity > low_stock_threshold"))
                .isEqualTo(185L);
        assertThat(queryLong(conn,
                "SELECT COUNT(*) FROM inventory_items WHERE available_quantity > 0 AND available_quantity <= low_stock_threshold"))
                .isEqualTo(25L);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM inventory_items WHERE available_quantity = 0"))
                .isEqualTo(40L);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM inventory_items WHERE version = 0"))
                .isEqualTo(StoreDatabasePreparer.TOTAL_PRODUCT_COUNT);

        assertInventorySku(conn, StoreDatabasePreparer.SEED_ACTIVE_SKU, 100_000, 1, 25);
        assertInventorySku(conn, StoreDatabasePreparer.SEED_SECONDARY_ACTIVE_SKU, 100_000, 2, 25);
        assertInventorySku(conn, StoreDatabasePreparer.SEED_LOW_STOCK_SKU, 6, 4, 15);
        assertInventorySku(conn, StoreDatabasePreparer.SEED_SCARCE_RESERVE_SKU, 18, 2, 25);
        assertInventorySku(conn, StoreDatabasePreparer.SEED_OUT_OF_STOCK_SKU, 0, 12, 10);
        assertInventorySku(conn, StoreDatabasePreparer.SEED_DISCONTINUED_SKU, 0, 0, 5);

        // 3. Promo codes
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM promo_codes"))
                .isEqualTo(StoreDatabasePreparer.SEED_PROMO_CODE_COUNT);
        assertPromoCode(conn, StoreDatabasePreparer.SEED_VALID_PROMO_CODE, "10.00", "0.00", "25.00", true);
        assertPromoCode(conn, "HIGHROLLER100", "0.00", "100.00", "500.00", true);
        assertPromoCode(conn, StoreDatabasePreparer.SEED_EXPIRED_PROMO_CODE, "20.00", "0.00", "20.00", true);
        assertPromoCode(conn, "DISABLED30", "30.00", "0.00", "50.00", false);

        // 4. Orders & Order Items
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM orders"))
                .isEqualTo(StoreDatabasePreparer.SEED_ORDER_COUNT);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM order_items"))
                .isEqualTo(19L);

        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT customer_id, customer_tier, status, expedited, idempotency_key, grand_total, cached_response_payload "
                        + "FROM orders WHERE id = ?")) {
            ps.setString(1, StoreDatabasePreparer.SEED_ORDER_ID);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("customer_id")).isEqualTo("cust-ord-replay");
                assertThat(CustomerTier.fromString(rs.getString("customer_tier"))).isEqualTo(CustomerTier.STANDARD);
                assertThat(OrderStatus.fromString(rs.getString("status"))).isEqualTo(OrderStatus.CONFIRMED);
                assertThat(rs.getBoolean("expedited")).isFalse();
                assertThat(rs.getString("idempotency_key")).isEqualTo(StoreDatabasePreparer.SEED_REPLAY_IDEMPOTENCY_KEY);
                assertThat(rs.getBigDecimal("grand_total")).isEqualByComparingTo(new BigDecimal("94.38"));
                String cachedPayload = rs.getString("cached_response_payload");
                assertThat(cachedPayload).isNotBlank();
                OrderResponse replayOrder = decodeOrderResponse(cachedPayload);
                assertThat(replayOrder.orderId()).isEqualTo(StoreDatabasePreparer.SEED_ORDER_ID);
                assertThat(replayOrder.idempotencyKey()).isEqualTo(StoreDatabasePreparer.SEED_REPLAY_IDEMPOTENCY_KEY);
                assertThat(replayOrder.idempotentReplay()).isTrue();
                assertThat(replayOrder.grandTotal()).isEqualByComparingTo("94.38");
                assertThat(replayOrder.lines()).hasSize(1);
                assertThat(replayOrder.lines().getFirst().sku()).isEqualTo(StoreDatabasePreparer.SEED_ACTIVE_SKU);
            }

            ps.setString(1, StoreDatabasePreparer.SEED_MISSING_ORDER_ID);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isFalse();
            }
        }
    }

    private static OrderResponse decodeOrderResponse(String json) {
        try {
            return ContractJson.mapper().readValue(json, OrderResponse.class);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to deserialize OrderResponse JSON: " + json, ex);
        }
    }

    private static void assertInventorySku(
            Connection conn,
            String sku,
            int expectedAvailable,
            int expectedReserved,
            int expectedThreshold) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT available_quantity, reserved_quantity, low_stock_threshold, version FROM inventory_items WHERE sku = ?")) {
            ps.setString(1, sku);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).as("Expected inventory item for SKU %s", sku).isTrue();
                assertThat(rs.getInt("available_quantity")).isEqualTo(expectedAvailable);
                assertThat(rs.getInt("reserved_quantity")).isEqualTo(expectedReserved);
                assertThat(rs.getInt("low_stock_threshold")).isEqualTo(expectedThreshold);
                assertThat(rs.getLong("version")).isZero();
            }
        }
    }

    private static void assertPromoCode(
            Connection conn,
            String code,
            String expectedPercent,
            String expectedFlat,
            String expectedMinSpend,
            boolean expectedActive) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT discount_percent, flat_discount_amount, minimum_spend, active FROM promo_codes WHERE code = ?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).as("Expected promo code %s", code).isTrue();
                assertThat(rs.getBigDecimal("discount_percent")).isEqualByComparingTo(expectedPercent);
                assertThat(rs.getBigDecimal("flat_discount_amount")).isEqualByComparingTo(expectedFlat);
                assertThat(rs.getBigDecimal("minimum_spend")).isEqualByComparingTo(expectedMinSpend);
                assertThat(rs.getBoolean("active")).isEqualTo(expectedActive);
            }
        }
    }

    private static long queryLong(Connection conn, String sql) throws SQLException {
        try (Statement stmt = conn.createStatement();
                ResultSet rs = stmt.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            return rs.getLong(1);
        }
    }
}
