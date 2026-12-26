package com.example.aotcache.dbsetup;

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
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.SQLITE_DIALECT_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.SQLITE_DRIVER_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.h2JdbcUrl;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.sqliteJdbcUrl;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.skuForIndex;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Dedicated CLI entry-point tests for property binding and database lifecycle. */
class StoreDatabasePreparerMainTest {

    @Test
    void cliMainReplacesConfiguredH2FileAndReleasesFileLocks(@TempDir Path tempDir) throws Exception {
        var staleDbFile = tempDir.resolve("retail.mv.db");
        Files.writeString(staleDbFile, "CORRUPTED_PRE_EXISTING_H2_DATA", StandardCharsets.UTF_8);
        var nestedDir = Files.createDirectories(tempDir.resolve("stale-subdir"));
        var staleMarker = nestedDir.resolve("leftover.trace.db");
        Files.writeString(staleMarker, "STALE_MARKER", StandardCharsets.UTF_8);

        StoreDatabasePreparerMain.main(new String[] {"--store.db.dir=" + tempDir.toAbsolutePath()});

        assertThat(staleMarker).exists();
        assertThat(staleDbFile).exists();
        assertThat(Files.size(staleDbFile)).isGreaterThan(4_096L);
        try (var entries = Files.list(tempDir)) {
            assertThat(entries.map(p -> p.getFileName().toString())).containsExactlyInAnyOrder("retail.mv.db", "stale-subdir");
        }
        // Immediate reopen proves that the CLI has closed its H2 connections and file locks.
        try (var conn = DriverManager.getConnection(h2JdbcUrl(tempDir), DEFAULT_H2_USERNAME, DEFAULT_H2_PASSWORD)) {
            assertRelationalSchemaPresent(conn);
        }
    }

    @Test
    void repeatedCliMainRunsDiscardMutations(@TempDir Path tempDir) throws Exception {
        var args = new String[] {"--store.db.dir=" + tempDir.toAbsolutePath()};
        StoreDatabasePreparerMain.main(args);
        var jdbcUrl = h2JdbcUrl(tempDir);
        try (var conn = DriverManager.getConnection(jdbcUrl, DEFAULT_H2_USERNAME, DEFAULT_H2_PASSWORD);
                var stmt = conn.createStatement()) {
            stmt.executeUpdate("UPDATE inventory_items SET available_quantity = 0, version = 7 WHERE sku = 'SKU-HOT-001'");
            stmt.executeUpdate("DELETE FROM order_items");
            stmt.executeUpdate("DELETE FROM orders");
        }

        StoreDatabasePreparerMain.main(args);

        try (var conn = DriverManager.getConnection(jdbcUrl, DEFAULT_H2_USERNAME, DEFAULT_H2_PASSWORD);
                var stmt = conn.createStatement()) {
            try (var rs = stmt.executeQuery("SELECT available_quantity, version FROM inventory_items WHERE sku = 'SKU-HOT-001'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt("available_quantity")).isEqualTo(100_000);
                assertThat(rs.getLong("version")).isZero();
            }
            try (var rs = stmt.executeQuery("SELECT COUNT(*) FROM orders")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getLong(1)).isEqualTo(10);
            }
            try (var rs = stmt.executeQuery("SELECT COUNT(*) FROM order_items")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getLong(1)).isEqualTo(19);
            }
        }
    }

    @Test
    void cliMainSupportsSqliteDatasourcePropertyOverrides(@TempDir Path tempDir) throws Exception {
        var unrelated = Files.writeString(tempDir.resolve("notes.txt"), "keep", StandardCharsets.UTF_8);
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

        assertThat(Files.readString(unrelated)).isEqualTo("keep");
        assertThat(sqliteFile).exists();
        assertThat(Files.size(sqliteFile)).isGreaterThan(4_096L);
        try (var conn = DriverManager.getConnection(jdbcUrl)) {
            assertRelationalSchemaPresent(conn);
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
        assertThatThrownBy(() -> skuForIndex(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> skuForIndex(251)).isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertRelationalSchemaPresent(Connection conn) throws SQLException {
        var metaData = conn.getMetaData();
        var tables = new HashSet<String>();
        try (var rs = metaData.getTables(null, null, "%", new String[] {"TABLE"})) {
            while (rs.next()) {
                tables.add(rs.getString("TABLE_NAME").toLowerCase(Locale.ROOT));
            }
        }
        assertThat(tables).contains("products", "inventory_items", "promo_codes", "orders", "order_items");
        assertTableColumns(metaData, "products", Set.of(
                "id", "sku", "name", "category", "description", "unit_price", "weight_kg", "popularity_score",
                "featured", "status", "replacement_skus_csv", "created_at"));
        assertTableColumns(metaData, "inventory_items", Set.of(
                "id", "sku", "available_quantity", "reserved_quantity", "low_stock_threshold", "warehouse_code", "updated_at", "version"));
        assertTableColumns(metaData, "promo_codes", Set.of(
                "id", "code", "description", "discount_percent", "flat_discount_amount", "minimum_spend", "active", "starts_at", "expires_at", "max_uses", "current_uses"));
        assertTableColumns(metaData, "orders", Set.of(
                "id", "customer_id", "customer_tier", "status", "expedited", "idempotency_key", "promo_code", "subtotal", "discount_total",
                "tax_amount", "shipping_fee", "grand_total", "loyalty_points_earned", "cached_response_payload", "created_at"));
        assertTableColumns(metaData, "order_items", Set.of("id", "order_id", "sku", "product_name", "quantity", "unit_price", "line_total"));
    }

    private static void assertTableColumns(DatabaseMetaData metaData, String tableName, Set<String> expectedColumns) throws SQLException {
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
}
