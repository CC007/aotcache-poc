package com.example.aotcache.store.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Wipes pre-existing database files in {@code store.db.dir} before {@code DataSource} creation
 * when {@code store.db.clean-on-startup} is enabled (default {@code true}).
 *
 * <p>Registered in {@code META-INF/spring.factories} so both standalone {@code StoreApplication}
 * runs and {@code @SpringBootTest} test contexts clean stale database files prior to HikariCP / H2
 * or SQLite opening the underlying files.
 */
public class StoreDatabaseCleanerListener implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {

    private static final Logger log = LoggerFactory.getLogger(StoreDatabaseCleanerListener.class);

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        ConfigurableEnvironment env = event.getEnvironment();
        boolean cleanOnStartup = env.getProperty("store.db.clean-on-startup", Boolean.class, true);
        String configuredDir = env.getProperty("store.db.dir", StoreDatabaseProperties.DEFAULT_DIR);
        Path dbDir = Path.of(configuredDir).toAbsolutePath().normalize();

        cleanDirectoryIfConfigured(dbDir, cleanOnStartup);
    }

    public static void cleanDirectoryIfConfigured(Path dbDir, boolean cleanOnStartup) {
        try {
            if (cleanOnStartup && Files.exists(dbDir)) {
                log.info("Cleaning store database directory before DataSource initialization: {}", dbDir);
                try (Stream<Path> walk = Files.walk(dbDir)) {
                    walk.sorted(Comparator.reverseOrder())
                            .filter(path -> !path.equals(dbDir))
                            .forEach(StoreDatabaseCleanerListener::deleteQuietlyOrFail);
                }
            }
            Files.createDirectories(dbDir);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to prepare store database directory: " + dbDir, ex);
        }
    }

    private static void deleteQuietlyOrFail(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to delete stale database file: " + path, ex);
        }
    }
}
