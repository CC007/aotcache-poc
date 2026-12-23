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
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.DEFAULT_H2_PASSWORD;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.DEFAULT_H2_USERNAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.H2_DRIVER_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.SQLITE_DIALECT_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.SQLITE_DRIVER_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.h2JdbcUrl;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.sqliteJdbcUrl;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.FEATURED_PRODUCT_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ACTIVE_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_DISCONTINUED_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_EXPIRED_PROMO_CODE;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_LOW_STOCK_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_MISSING_ORDER_ID;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ORDER_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ORDER_ID;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_OUT_OF_STOCK_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_PROMO_CODE_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_REPLAY_IDEMPOTENCY_KEY;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_SCARCE_RESERVE_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_SECONDARY_ACTIVE_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_VALID_PROMO_CODE;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.TOTAL_PRODUCT_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.skuForIndex;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Dedicated CLI entry-point tests for {@link StoreDatabasePreparerMain#main(String[])}, verifying
 * command-line property binding and clean release of JDBC connections and file locks on exit.
 */
class StoreDatabasePreparerMainTest {

    @Test
    void cliMainWipesStaleFilesSeedsH2ViaApplicationYmlDefaultsAndReleasesFileLocks(@TempDir Path tempDir)
            throws Exception {
        var staleDbFile = tempDir.resolve("retail.mv.db");
        Files.writeString(staleDbFile, "CORRUPTED_PRE_EXISTING_H2_DATA", StandardCharsets.UTF_8);
        var nestedDir = Files.createDirectories(tempDir.resolve("stale-subdir"));
        var staleMarker = nestedDir.resolve("leftover.trace.db");
        Files.writeString(staleMarker, "STALE_MARKER", StandardCharsets.UTF_8);

        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + tempDir.toAbsolutePath()
        });

        assertThat(Files.exists(staleMarker)).isTrue();
        assertThat(Files.exists(nestedDir)).isTrue();
        assertThat(Files.exists(staleDbFile)).isTrue();
        assertThat(Files.size(staleDbFile)).isGreaterThan(4_096L);

        try (var entries = Files.list(tempDir)) {
            var fileNames = entries.map(p -> p.getFileName().toString()).toList();
            assertThat(fileNames).containsExactlyInAnyOrder("retail.mv.db", "stale-subdir");
        }

        // Immediate reopen with AUTO_SERVER=FALSE proves all JDBC connections and H2 file locks were closed.
        try (var conn = DriverManager.getConnection(h2JdbcUrl(tempDir), DEFAULT_H2_USERNAME, DEFAULT_H2_PASSWORD)) {
            assertRelationalSchemaPresent(conn);
            assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void repeatedCliMainRunsAreIdempotentAndDiscardMutations(@TempDir Path tempDir) throws Exception {
        var args = new String[] {
            "--store.db.dir=" + tempDir.toAbsolutePath()
        };
        StoreDatabasePreparerMain.main(args);

        var jdbcUrl = h2JdbcUrl(tempDir);
        try (var conn = DriverManager.getConnection(jdbcUrl, DEFAULT_H2_USERNAME, DEFAULT_H2_PASSWORD);
                var stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE inventory_items SET available_quantity = 0, version = 7 WHERE sku = 'SKU-HOT-001'");
            stmt.executeUpdate("DELETE FROM order_items");
            stmt.executeUpdate("DELETE FROM orders");
        }

        StoreDatabasePreparerMain.main(args);

        try (var conn = DriverManager.getConnection(jdbcUrl, DEFAULT_H2_USERNAME, DEFAULT_H2_PASSWORD)) {
            assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void cliMainSupportsSqliteDatasourcePropertyOverrides(@TempDir Path tempDir) throws Exception {
        var staleFile = tempDir.resolve("stale-sqlite-marker.txt");
        Files.writeString(staleFile, "stale", StandardCharsets.UTF_8);

        var sqliteFile = tempDir.resolve("cli-retail.sqlite");
        Files.writeString(sqliteFile, "INVALID_SQLITE_PLACEHOLDER", StandardCharsets.UTF_8);
        var jdbcUrl = sqliteJdbcUrl(sqliteFile);

        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + tempDir.toAbsolutePath(),
            "--spring.datasource.url=" + jdbcUrl,
            "--spring.datasource.driver-class-name=" + SQLITE_DRIVER_CLASS_NAME,
            "--spring.datasource.username=",
            "--spring.datasource.password=",
            "--spring.jpa.database-platform=" + SQLITE_DIALECT_CLASS_NAME
        });

        assertThat(Files.exists(staleFile)).isTrue();
        assertThat(Files.exists(sqliteFile)).isTrue();
        assertThat(Files.size(sqliteFile)).isGreaterThan(4_096L);

        try (var conn = DriverManager.getConnection(jdbcUrl)) {
            assertRelationalSchemaPresent(conn);
            assertDeterministicFixtureContents(conn);
        }
    }

    @Test
    void skuForIndexValidatesBoundsAndMapsCanonicalFixtureSkus() {
        assertThat(skuForIndex(1)).isEqualTo("SKU-HOT-001");
        assertThat(skuForIndex(2)).isEqualTo("SKU-HOT-002");
        assertThat(skuForIndex(3)).isEqualTo("SKU-0003");
        assertThat(skuForIndex(171)).isEqualTo("SKU-LOW-001");
        assertThat(skuForIndex(172)).isEqualTo("SKU-SCARCE-001");
        assertThat(skuForIndex(191)).isEqualTo("SKU-OOS-001");
        assertThat(skuForIndex(201)).isEqualTo("SKU-DISC-001");
        assertThat(skuForIndex(250)).isEqualTo("SKU-0250");

        assertThatThrownBy(() -> skuForIndex(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> skuForIndex(251))
                .isInstanceOf(IllegalArgumentException.class);
    }

    static void assertRelationalSchemaPresent(Connection conn) throws SQLException {
        var metaData = conn.getMetaData();
        var tables = new HashSet<String>();
        try (var rs = metaData.getTables(null, null, "%", new String[] {"TABLE"})) {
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
        var actualColumns = new HashSet<String>();
        for (var pattern : List.of(tableName, tableName.toUpperCase(Locale.ROOT))) {
            try (var rs = metaData.getColumns(null, null, pattern, "%")) {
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
                .isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM products WHERE featured = TRUE AND status = 'ACTIVE'"))
                .isEqualTo(FEATURED_PRODUCT_COUNT);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM products WHERE status = 'DISCONTINUED'"))
                .isEqualTo(25L);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM products WHERE status = 'ACTIVE'"))
                .isEqualTo(225L);

        try (var ps = conn.prepareStatement(
                "SELECT name, category, unit_price, featured, status, replacement_skus_csv FROM products WHERE sku = ?")) {
            ps.setString(1, SEED_ACTIVE_SKU);
            try (var rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("name")).isEqualTo("Apex Noise-Canceling Headphones #1");
                assertThat(rs.getString("category")).isEqualTo("ELECTRONICS");
                assertThat(rs.getBigDecimal("unit_price")).isEqualByComparingTo(new BigDecimal("79.99"));
                assertThat(rs.getBoolean("featured")).isTrue();
                assertThat(ProductStatus.fromString(rs.getString("status"))).isEqualTo(ProductStatus.ACTIVE);
                assertThat(rs.getString("replacement_skus_csv")).isNull();
            }

            ps.setString(1, SEED_DISCONTINUED_SKU);
            try (var rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(ProductStatus.fromString(rs.getString("status"))).isEqualTo(ProductStatus.DISCONTINUED);
                assertThat(rs.getBoolean("featured")).isFalse();
                assertThat(rs.getString("replacement_skus_csv")).isEqualTo("SKU-HOT-001,SKU-0009");
            }
        }

        // 2. Inventory items
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM inventory_items"))
                .isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM inventory_items WHERE available_quantity > low_stock_threshold"))
                .isEqualTo(185L);
        assertThat(queryLong(conn,
                "SELECT COUNT(*) FROM inventory_items WHERE available_quantity > 0 AND available_quantity <= low_stock_threshold"))
                .isEqualTo(25L);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM inventory_items WHERE available_quantity = 0"))
                .isEqualTo(40L);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM inventory_items WHERE version = 0"))
                .isEqualTo(TOTAL_PRODUCT_COUNT);

        assertInventorySku(conn, SEED_ACTIVE_SKU, 100_000, 1, 25);
        assertInventorySku(conn, SEED_SECONDARY_ACTIVE_SKU, 100_000, 2, 25);
        assertInventorySku(conn, SEED_LOW_STOCK_SKU, 6, 4, 15);
        assertInventorySku(conn, SEED_SCARCE_RESERVE_SKU, 18, 2, 25);
        assertInventorySku(conn, SEED_OUT_OF_STOCK_SKU, 0, 12, 10);
        assertInventorySku(conn, SEED_DISCONTINUED_SKU, 0, 0, 5);

        // 3. Promo codes
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM promo_codes"))
                .isEqualTo(SEED_PROMO_CODE_COUNT);
        assertPromoCode(conn, SEED_VALID_PROMO_CODE, "10.00", "0.00", "25.00", true);
        assertPromoCode(conn, "HIGHROLLER100", "0.00", "100.00", "500.00", true);
        assertPromoCode(conn, SEED_EXPIRED_PROMO_CODE, "20.00", "0.00", "20.00", true);
        assertPromoCode(conn, "DISABLED30", "30.00", "0.00", "50.00", false);

        // 4. Orders & Order Items
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM orders"))
                .isEqualTo(SEED_ORDER_COUNT);
        assertThat(queryLong(conn, "SELECT COUNT(*) FROM order_items"))
                .isEqualTo(19L);

        try (var ps = conn.prepareStatement(
                "SELECT customer_id, customer_tier, status, expedited, idempotency_key, grand_total, cached_response_payload "
                        + "FROM orders WHERE id = ?")) {
            ps.setString(1, SEED_ORDER_ID);
            try (var rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("customer_id")).isEqualTo("cust-ord-replay");
                assertThat(CustomerTier.fromString(rs.getString("customer_tier"))).isEqualTo(CustomerTier.STANDARD);
                assertThat(OrderStatus.fromString(rs.getString("status"))).isEqualTo(OrderStatus.CONFIRMED);
                assertThat(rs.getBoolean("expedited")).isFalse();
                assertThat(rs.getString("idempotency_key")).isEqualTo(SEED_REPLAY_IDEMPOTENCY_KEY);
                assertThat(rs.getBigDecimal("grand_total")).isEqualByComparingTo(new BigDecimal("94.38"));
                var cachedPayload = rs.getString("cached_response_payload");
                assertThat(cachedPayload).isNotBlank();
                var replayOrder = decodeOrderResponse(cachedPayload);
                assertThat(replayOrder.orderId()).isEqualTo(SEED_ORDER_ID);
                assertThat(replayOrder.idempotencyKey()).isEqualTo(SEED_REPLAY_IDEMPOTENCY_KEY);
                assertThat(replayOrder.idempotentReplay()).isTrue();
                assertThat(replayOrder.grandTotal()).isEqualByComparingTo("94.38");
                assertThat(replayOrder.lines()).hasSize(1);
                assertThat(replayOrder.lines().getFirst().sku()).isEqualTo(SEED_ACTIVE_SKU);
            }

            ps.setString(1, SEED_MISSING_ORDER_ID);
            try (var rs = ps.executeQuery()) {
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
        try (var ps = conn.prepareStatement(
                "SELECT available_quantity, reserved_quantity, low_stock_threshold, version FROM inventory_items WHERE sku = ?")) {
            ps.setString(1, sku);
            try (var rs = ps.executeQuery()) {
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
        try (var ps = conn.prepareStatement(
                "SELECT discount_percent, flat_discount_amount, minimum_spend, active FROM promo_codes WHERE code = ?")) {
            ps.setString(1, code);
            try (var rs = ps.executeQuery()) {
                assertThat(rs.next()).as("Expected promo code %s", code).isTrue();
                assertThat(rs.getBigDecimal("discount_percent")).isEqualByComparingTo(expectedPercent);
                assertThat(rs.getBigDecimal("flat_discount_amount")).isEqualByComparingTo(expectedFlat);
                assertThat(rs.getBigDecimal("minimum_spend")).isEqualByComparingTo(expectedMinSpend);
                assertThat(rs.getBoolean("active")).isEqualTo(expectedActive);
            }
        }
    }

    private static long queryLong(Connection conn, String sql) throws SQLException {
        try (var stmt = conn.createStatement();
                var rs = stmt.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            return rs.getLong(1);
        }
    }
}
