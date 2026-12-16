package com.example.aotcache.store.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Utility that wipes stale database files in {@code store.db.dir} before {@code DataSource}
 * initialization when {@code store.db.clean-on-startup=true} (default {@code true}).
 */
public final class StoreDatabaseCleanerListener {

    private static final Logger log = LoggerFactory.getLogger(StoreDatabaseCleanerListener.class);

    private StoreDatabaseCleanerListener() {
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
