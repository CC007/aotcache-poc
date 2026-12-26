package com.example.aotcache.dbsetup;

import com.example.aotcache.dbsetup.H2StartupWipeAndSeedIntegrationTest.PersistenceValidateTestApplication;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;

import static java.util.Objects.requireNonNull;

/**
 * Shared test support for two-phase {@code :store-db-setup} integration tests.
 *
 * <p>Production execution separates database setup from runtime server boot into two distinct
 * processes:
 * <ol>
 *   <li><b>Setup phase ({@link StoreDatabasePreparerMain})</b>: Removes the configured database
 *       file and known sidecars in {@code store.db.dir} while preserving unrelated files,
 *       auto-generates the relational schema from {@code :store-persistence}
 *       entities ({@code spring.jpa.hibernate.ddl-auto=create}), seeds deterministic retail
 *       fixtures via {@link StoreSeedDataInitializer}, and closes its Spring context so all JDBC
 *       connections and file locks are released.</li>
 *   <li><b>Validate phase ({@link PersistenceValidateTestApplication})</b>: Boots a minimal
 *       read/write JPA context with {@code spring.jpa.hibernate.ddl-auto=validate} (and without
 *       directory wiping or seeding), mirroring how {@code :store-app} connects to an
 *       already-populated database at runtime.</li>
 * </ol>
 */
enum StoreDbSetupTestSupport {
    ; // no instance

    static final String H2_DRIVER_CLASS_NAME = "org.h2.Driver";
    static final String DEFAULT_H2_USERNAME = "sa";
    static final String DEFAULT_H2_PASSWORD = "";
    static final String SQLITE_DRIVER_CLASS_NAME = "org.sqlite.JDBC";
    static final String SQLITE_DIALECT_CLASS_NAME = "org.hibernate.community.dialect.SQLiteDialect";

    static String h2JdbcUrl(Path dbDir) {
        var normalizedDir = requireNonNull(dbDir, "dbDir").toAbsolutePath().normalize();
        return "jdbc:h2:file:" + normalizedDir.resolve("retail") + ";AUTO_SERVER=FALSE";
    }

    static String sqliteJdbcUrl(Path sqliteFile) {
        var normalizedFile = requireNonNull(sqliteFile, "sqliteFile").toAbsolutePath().normalize();
        return "jdbc:sqlite:" + normalizedFile;
    }

    /**
     * Boots {@link StoreDatabasePreparerMain} in a non-web Spring Boot context using the default H2
     * settings from {@code application.yml} pointed at {@code dbDir}, then closes the context so
     * HikariCP releases all H2 file locks before subsequent {@code ddl-auto=validate} contexts open
     * the database.
     */
    static void runDatabaseSetupContext(Path dbDir) {
        runDatabaseSetupContext(dbDir, Map.of());
    }

    /**
     * Boots {@link StoreDatabasePreparerMain} in a non-web Spring Boot context with high-priority
     * test property overrides (such as SQLite datasource and dialect settings), then closes the
     * context so all connections and file locks are released.
     */
    static void runDatabaseSetupContext(Path dbDir, Map<String, String> propertyOverrides) {
        requireNonNull(dbDir, "dbDir");
        requireNonNull(propertyOverrides, "propertyOverrides");

        var mergedProperties = new LinkedHashMap<String, String>();
        mergedProperties.put("store.db.dir", dbDir.toAbsolutePath().normalize().toString());
        mergedProperties.putAll(propertyOverrides);

        var environment = new StandardEnvironment();
        TestPropertyValues.of(mergedProperties).applyTo(environment);
        try (var ignored = new SpringApplicationBuilder(StoreDatabasePreparerMain.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .environment(environment)
                .run()) {
            // StoreSeedDataInitializer runs during context startup; closing the context shuts down
            // EntityManagerFactory and HikariDataSource cleanly.
        }
    }

    /**
     * Opens a non-web {@link PersistenceValidateTestApplication} context with
     * {@code spring.jpa.hibernate.ddl-auto=validate} against an H2 {@code jdbcUrl}. Callers own
     * closing the returned context.
     */
    static ConfigurableApplicationContext openH2ValidateContext(String jdbcUrl) {
        requireNonNull(jdbcUrl, "jdbcUrl");
        var properties = Map.of(
                "spring.datasource.url", jdbcUrl,
                "spring.datasource.driver-class-name", H2_DRIVER_CLASS_NAME,
                "spring.datasource.username", DEFAULT_H2_USERNAME,
                "spring.datasource.password", DEFAULT_H2_PASSWORD,
                "spring.jpa.open-in-view", "false",
                "spring.jpa.hibernate.ddl-auto", "validate",
                "spring.jpa.properties.hibernate.jdbc.time_zone", "UTC");

        return new SpringApplicationBuilder(PersistenceValidateTestApplication.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .initializers(context -> applyHighPriorityProperties(context, properties))
                .run();
    }

    private static void applyHighPriorityProperties(
            ConfigurableApplicationContext context,
            Map<String, String> properties) {
        var pairs = properties.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .toArray(String[]::new);
        TestPropertyValues.of(pairs).applyTo(context);
    }
}
