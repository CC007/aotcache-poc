package com.example.aotcache.launcher;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Allocates and cleans isolated per-run persistent database directories for file-backed H2 and SQLite runs.
 */
public final class DatabaseDirectoryManager {

    private static final List<String> KNOWN_DB_SUFFIXES = List.of(
            ".mv.db",
            ".trace.db",
            ".lock.db",
            ".db",
            ".db-wal",
            ".db-shm",
            ".db-journal",
            "-wal",
            "-shm",
            "-journal"
    );

    private DatabaseDirectoryManager() {
    }

    /**
     * Allocates a fresh, empty per-run directory under {@code baseDirectory} named for the engine and run id.
     */
    public static Path allocateIsolatedDirectory(Path baseDirectory, DatabaseEngine engine) {
        Objects.requireNonNull(baseDirectory, "baseDirectory must not be null");
        Objects.requireNonNull(engine, "engine must not be null");
        String folderName = engine.cliValue() + "-run-" + ProcessHandle.current().pid() + "-"
                + UUID.randomUUID().toString().substring(0, 8);
        Path targetDir = baseDirectory.toAbsolutePath().normalize().resolve(folderName);
        return prepareCleanDirectory(targetDir);
    }

    /**
     * Ensures {@code dbDirectory} exists and contains no prior database artifacts or files.
     */
    public static Path prepareCleanDirectory(Path dbDirectory) {
        Objects.requireNonNull(dbDirectory, "dbDirectory must not be null");
        Path normalized = dbDirectory.toAbsolutePath().normalize();
        try {
            if (Files.exists(normalized)) {
                deleteRecursively(normalized);
            }
            Files.createDirectories(normalized);
            return normalized;
        } catch (IOException e) {
            throw new ProcessLaunchException("Failed to prepare clean database directory: " + normalized, e);
        }
    }

    /**
     * Deletes known H2 / SQLite database files inside {@code dbDirectory} while preserving the directory itself,
     * creating the directory if it does not yet exist.
     */
    public static Path cleanDatabaseFilesOnly(Path dbDirectory) {
        Objects.requireNonNull(dbDirectory, "dbDirectory must not be null");
        Path normalized = dbDirectory.toAbsolutePath().normalize();
        try {
            Files.createDirectories(normalized);
            try (Stream<Path> entries = Files.list(normalized)) {
                for (Path entry : entries.toList()) {
                    if (Files.isRegularFile(entry) && isDatabaseArtifact(entry.getFileName().toString())) {
                        Files.deleteIfExists(entry);
                    }
                }
            }
            return normalized;
        } catch (IOException e) {
            throw new ProcessLaunchException("Failed to clean database files in: " + normalized, e);
        }
    }

    /**
     * Deletes {@code directory} and all nested contents if present.
     */
    public static void deleteRecursively(Path directory) {
        Objects.requireNonNull(directory, "directory must not be null");
        Path normalized = directory.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            return;
        }
        try {
            Files.walkFileTree(normalized, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    if (exc != null) {
                        throw exc;
                    }
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // Fallback reverse-order stream cleanup if walkFileTree hit transient file locks
            try (Stream<Path> walk = Files.walk(normalized)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
                throw new ProcessLaunchException("Failed to delete directory recursively: " + normalized, e);
            }
        }
    }

    static boolean isDatabaseArtifact(String fileName) {
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        for (String suffix : KNOWN_DB_SUFFIXES) {
            if (lower.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }
}
