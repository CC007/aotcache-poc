package com.example.aotcache.dbsetup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import static java.util.Objects.requireNonNull;
import static java.util.function.Predicate.not;

/**
 * Programmatic facade and canonical fixture constants for pre-startup store database preparation.
 *
 * <p>Executes outside {@code :store-app} by delegating to {@link StoreDatabasePreparerMain}, a
 * non-web Spring Boot application scanning {@code :store-persistence}'s {@code @Entity} and
 * {@code @Repository} definitions with {@code spring.jpa.hibernate.ddl-auto=create}. This avoids
 * duplicating SQL DDL or raw JDBC insert statements while keeping {@code :store-app} and
 * {@code :store-db-setup} completely decoupled from one another.
 */
public enum StoreDatabasePreparer {
    ; // no instance

    public static final int TOTAL_PRODUCT_COUNT = 250;
    public static final int FEATURED_PRODUCT_COUNT = 30;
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

    /**
     * Wipes {@code dbDir} and prepares a clean file-backed H2 database at
     * {@code jdbc:h2:file:<dbDir>/retail;AUTO_SERVER=FALSE}.
     */
    public static void prepare(Path dbDir) {
        requireNonNull(dbDir, "dbDir");
        Path normalizedDir = dbDir.toAbsolutePath().normalize();
        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + normalizedDir
        });
    }

    /**
     * Wipes {@code config.dbDir()}, runs {@link StoreDatabasePreparerMain} with the configured
     * datasource overrides and {@code spring.jpa.hibernate.ddl-auto=create}, persists the
     * deterministic dataset via Spring Data JPA repositories, and closes the context so all JDBC
     * connections and file locks are released.
     */
    public static void prepare(StoreDatabaseConfig config) {
        requireNonNull(config, "config");
        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + config.dbDir(),
            "--spring.datasource.url=" + config.jdbcUrl(),
            "--spring.datasource.driver-class-name=" + config.driverClassName(),
            "--spring.datasource.username=" + config.username(),
            "--spring.datasource.password=" + config.password(),
            "--spring.jpa.database-platform=" + config.hibernateDialectClassName()
        });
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

    private static void deleteOrFail(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to delete stale database file: " + path, ex);
        }
    }
}
