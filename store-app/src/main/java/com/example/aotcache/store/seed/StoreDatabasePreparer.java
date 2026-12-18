package com.example.aotcache.store.seed;

import com.example.aotcache.store.StoreApplication;
import com.example.aotcache.store.config.StoreDatabaseProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static java.util.Objects.requireNonNull;
import static java.util.function.Predicate.not;

/**
 * Standalone pre-run database preparation utility and CLI entrypoint that wipes stale database
 * files and deterministically seeds the store dataset <em>before</em> {@code :store-app} starts.
 *
 * <p>Keeping database directory wiping and dataset seeding out of {@code :store-app}'s runtime boot
 * path ensures cold-start TTFR measurements and {@code AOTCache} profiles reflect pure application
 * startup against an already-populated database.
 */
public enum StoreDatabasePreparer {
    ; // no instance

    public static final String PREPARE_DB_ARG = "--prepare-db";

    private static final Logger log = LoggerFactory.getLogger(StoreDatabasePreparer.class);
    private static final String STORE_DB_DIR_PREFIX = "--store.db.dir=";
    private static final String STORE_DATA_DIR_PREFIX = "--store.data.dir=";

    /**
     * Standalone CLI entrypoint invoked by the Gradle {@code prepareStoreDb} task or external
     * benchmark/integration test harnesses prior to starting {@code :store-app}.
     */
    public static void main(String[] args) {
        Path dbDir = resolveTargetDirectory(args);
        prepareDatabase(dbDir, args);
    }

    /**
     * Wipes any existing files in {@code dbDir}, creates a non-web Spring context with the provided
     * property overrides, initializes the schema, seeds the deterministic retail dataset, and closes
     * the context cleanly so file locks are released before {@code :store-app} boots.
     */
    public static void prepareDatabase(Path dbDir, String... extraArgs) {
        requireNonNull(dbDir, "dbDir");
        Path normalizedDir = dbDir.toAbsolutePath().normalize();
        cleanDatabaseDirectory(normalizedDir);

        List<String> runArgs = new ArrayList<>();
        if (extraArgs != null) {
            for (String arg : extraArgs) {
                if (arg != null
                        && !PREPARE_DB_ARG.equals(arg)
                        && !arg.startsWith(STORE_DB_DIR_PREFIX)
                        && !arg.startsWith(STORE_DATA_DIR_PREFIX)) {
                    runArgs.add(arg);
                }
            }
        }
        runArgs.add(STORE_DB_DIR_PREFIX + normalizedDir);

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(StoreApplication.class)
                .web(WebApplicationType.NONE)
                .run(runArgs.toArray(String[]::new))) {
            context.getBean(StoreDataSeeder.class).seedIfEmpty();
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
                log.info("Cleaning store database directory prior to seeding: {}", normalizedDir);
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

    static Path resolveTargetDirectory(String[] args) {
        String resolved = null;
        if (args != null) {
            for (String arg : args) {
                if (arg == null) {
                    continue;
                }
                if (arg.startsWith(STORE_DB_DIR_PREFIX)) {
                    resolved = arg.substring(STORE_DB_DIR_PREFIX.length());
                } else if (arg.startsWith(STORE_DATA_DIR_PREFIX)) {
                    resolved = arg.substring(STORE_DATA_DIR_PREFIX.length());
                }
            }
        }
        if (resolved == null || resolved.isBlank()) {
            resolved = System.getProperty("store.db.dir",
                    System.getProperty("store.data.dir", StoreDatabaseProperties.DEFAULT_DIR));
        }
        return Path.of(resolved).toAbsolutePath().normalize();
    }

    private static void deleteOrFail(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to delete stale database file: " + path, ex);
        }
    }
}
