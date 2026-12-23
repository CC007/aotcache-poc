package com.example.aotcache.dbsetup;

import static java.util.Objects.requireNonNull;
import static java.util.function.Predicate.not;

import com.example.aotcache.store.config.StorePersistenceConfig;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Import;

/**
 * Standalone non-web Spring Boot application ({@code store-db-setup.jar} / {@code :store-db-setup:bootRun})
 * that wipes stale database files in {@code store.db.dir}, auto-generates the JPA schema from
 * {@code :store-persistence}'s {@code @Entity} definitions ({@code spring.jpa.hibernate.ddl-auto=create}),
 * deterministically seeds the retail fixtures, and closes its context so all JDBC connections and
 * file locks are released before {@code store-app} starts.
 */
@SpringBootApplication
@Import(StorePersistenceConfig.class)
public class StoreDatabasePreparerMain {

    public static void main(String[] args) {
        try (var ignored = new SpringApplicationBuilder(StoreDatabasePreparerMain.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .run(args)) {
            // StoreSeedDataInitializer runs during context startup; closing the context shuts down
            // EntityManagerFactory and HikariDataSource cleanly.
        }
    }

    static void cleanDatabaseDirectory(Path dbDir) {
        requireNonNull(dbDir, "dbDir");
        var normalizedDir = dbDir.toAbsolutePath().normalize();
        try {
            if (Files.exists(normalizedDir)) {
                try (var walk = Files.walk(normalizedDir)) {
                    walk.sorted(Comparator.reverseOrder())
                            .filter(not(normalizedDir::equals))
                            .forEach(StoreDatabasePreparerMain::deleteOrFail);
                }
            }
            Files.createDirectories(normalizedDir);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to clean store database directory: " + normalizedDir, ex);
        }
    }

    private static void deleteOrFail(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to delete stale database file: " + path, ex);
        }
    }
}
