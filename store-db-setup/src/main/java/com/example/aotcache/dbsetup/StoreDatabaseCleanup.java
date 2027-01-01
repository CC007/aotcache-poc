package com.example.aotcache.dbsetup;

import com.google.errorprone.annotations.Var;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/** Cleans only the configured file database and its known sidecars, never directory contents. */
enum StoreDatabaseCleanup {
    ; // no instance

    static void clean(String directory, String jdbcUrl) {
        if (directory.isBlank()) {
            throw new IllegalArgumentException("store.db.dir must be a dedicated directory");
        }
        var supplied = Path.of(directory);
        rejectTraversal(supplied);
        var dir = supplied.toAbsolutePath().normalize();
        var workingDir = Path.of("").toAbsolutePath().normalize();
        var home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        var temp = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
        if (dir.getParent() == null || workingDir.startsWith(dir) || home.startsWith(dir) || dir.equals(temp)) {
            throw new IllegalArgumentException("Unsafe store.db.dir: " + directory);
        }
        var names = databaseFiles(dir, jdbcUrl);
        try {
            @Var var current = dir.getRoot();
            for (var part : dir) {
                current = current.resolve(part);
                if (Files.isSymbolicLink(current)) {
                    throw new IllegalArgumentException("Symlink in store.db.dir: " + current);
                }
            }
            Files.createDirectories(dir);
            if (!dir.toRealPath().equals(dir)) {
                throw new IllegalArgumentException("store.db.dir must resolve without symlinks: " + dir);
            }
            try (var stream = Files.newDirectoryStream(dir.getRoot())) {
                if (!(stream instanceof SecureDirectoryStream<Path> secure)) {
                    throw new IllegalStateException("Secure directory operations are required for database cleanup: " + dir);
                }
                cleanRelative(secure, dir, 0, names);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to clean store database directory: " + dir, ex);
        }
    }

    private static void cleanRelative(SecureDirectoryStream<Path> parent, Path dir, int index, List<String> names)
            throws IOException {
        if (index < dir.getNameCount()) {
            try (var child = parent.newDirectoryStream(dir.getName(index), LinkOption.NOFOLLOW_LINKS)) {
                cleanRelative(child, dir, index + 1, names);
            }
            return;
        }
        // Validate all candidates before deleting any. Relative operations never follow a directory symlink.
        for (var name : names) {
            var view = parent.getFileAttributeView(Path.of(name), BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            try {
                BasicFileAttributes attributes = view.readAttributes();
                if (!attributes.isRegularFile()) {
                    throw new IllegalArgumentException("Database path is not a regular file: " + dir.resolve(name));
                }
            } catch (java.nio.file.NoSuchFileException ignored) {
                // A missing stale file needs no cleanup.
            }
        }
        for (var name : names) {
            try {
                parent.deleteFile(Path.of(name));
            } catch (java.nio.file.NoSuchFileException ignored) {
                // The file was already absent.
            }
        }
    }

    private static List<String> databaseFiles(Path dir, String url) {
        String file;
        List<String> suffixes;
        if (url.startsWith("jdbc:h2:file:")) {
            file = url.substring("jdbc:h2:file:".length()).split(";", 2)[0];
            suffixes = List.of(".mv.db", ".trace.db", ".lock.db", ".temp.db", ".newFile", ".tempFile");
        } else if (url.startsWith("jdbc:sqlite:") && !url.equals("jdbc:sqlite::memory:")) {
            file = url.substring("jdbc:sqlite:".length());
            suffixes = List.of("", "-journal", "-wal", "-shm");
        } else {
            return List.of();
        }
        if (file.isBlank() || file.contains("?") || file.startsWith("file:")) {
            throw new IllegalArgumentException("Unsupported file database URL: " + url);
        }
        var path = Path.of(file);
        rejectTraversal(path);
        var absolute = path.toAbsolutePath().normalize();
        if (!dir.equals(absolute.getParent())) {
            throw new IllegalArgumentException("Database file must be directly inside store.db.dir: " + url);
        }
        var names = new ArrayList<String>();
        for (var suffix : suffixes) {
            names.add(absolute.getFileName() + suffix);
        }
        return names;
    }

    private static void rejectTraversal(Path path) {
        for (var part : path) {
            if (part.toString().equals("..")) {
                throw new IllegalArgumentException("Path traversal is not allowed: " + path);
            }
        }
    }
}
