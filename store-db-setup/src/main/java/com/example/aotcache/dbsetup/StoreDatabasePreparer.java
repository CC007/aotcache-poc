package com.example.aotcache.dbsetup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static java.util.Objects.requireNonNull;
import static java.util.function.Predicate.not;

/**
 * Pre-startup store database cleaner, JPA schema generator, and deterministic fixture seeder.
 *
 * <p>Executes outside {@code :store-app} by wiping stale database files and booting a non-web
 * Spring Boot JPA context over {@code :store-app}'s {@code @Entity} and {@code @Repository}
 * definitions with {@code spring.jpa.hibernate.ddl-auto=create}. This avoids duplicating SQL DDL or
 * raw JDBC insert statements while keeping {@code :store-app}'s runtime startup ({@code ddl-auto=validate})
 * and Java Leyden {@code AOTCache} training profiles completely free of cleaning/seeding work.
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

    /**
     * Wipes {@code dbDir} and prepares a clean file-backed H2 database at
     * {@code jdbc:h2:file:<dbDir>/retail;AUTO_SERVER=FALSE}.
     */
    public static void prepare(Path dbDir) {
        prepare(StoreDatabaseConfig.forH2Directory(dbDir));
    }

    /**
     * Wipes {@code config.dbDir()}, runs a non-web Spring Boot JPA context with
     * {@code spring.jpa.hibernate.ddl-auto=create} to generate all tables/indexes directly from
     * {@code :store-app}'s {@code @Entity} classes, persists the deterministic dataset via Spring Data
     * JPA repositories, and closes the context so all JDBC connections and file locks are released.
     */
    public static void prepare(StoreDatabaseConfig config) {
        requireNonNull(config, "config");
        cleanDatabaseDirectory(config.dbDir());

        try (ConfigurableApplicationContext ignored = new SpringApplicationBuilder(StoreDatabaseSetupJpaConfiguration.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .run(buildCommandLineArgs(config))) {
            // StoreSeedDataInitializer runs inside @Transactional during context startup;
            // closing the context shuts down EntityManagerFactory and HikariDataSource cleanly.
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
        return StoreSeedDataInitializer.deterministicUuid(namespaceKey);
    }

    private static String[] buildCommandLineArgs(StoreDatabaseConfig config) {
        List<String> args = new java.util.ArrayList<>(16);
        args.add("--spring.main.banner-mode=off");
        args.add("--spring.datasource.url=" + config.jdbcUrl());
        args.add("--spring.datasource.driver-class-name=" + config.driverClassName());
        args.add("--spring.datasource.username=" + config.username());
        args.add("--spring.datasource.password=" + config.password());
        args.add("--spring.datasource.hikari.maximum-pool-size=1");
        if (config.isSqlite()) {
            args.add("--spring.datasource.hikari.connection-init-sql=PRAGMA foreign_keys = ON");
        }
        args.add("--spring.jpa.open-in-view=false");
        args.add("--spring.jpa.database-platform=" + config.hibernateDialectClassName());
        args.add("--spring.jpa.hibernate.ddl-auto=create");
        args.add("--spring.jpa.properties.hibernate.jdbc.time_zone=UTC");
        args.add("--spring.jpa.properties.hibernate.jdbc.batch_size=50");
        args.add("--spring.jpa.properties.hibernate.order_inserts=true");
        args.add("--spring.jpa.properties.hibernate.order_updates=true");
        return args.toArray(String[]::new);
    }

    private static void deleteOrFail(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to delete stale database file: " + path, ex);
        }
    }
}
