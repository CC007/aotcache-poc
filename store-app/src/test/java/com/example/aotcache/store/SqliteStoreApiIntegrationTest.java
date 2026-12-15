package com.example.aotcache.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.store.contract.DatabaseEngine;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "app.db.engine=sqlite",
            "app.db.dir=build/test-data/sqlite-it"
        }
)
class SqliteStoreApiIntegrationTest extends AbstractStoreApiIntegrationTest {

    private static final Path DB_DIR = preparePrePopulatedDirectory();
    private static final Path STALE_DB_MARKER = DB_DIR.resolve("stale-before-boot.db");
    private static final Path STALE_WAL_MARKER = DB_DIR.resolve("stale-before-boot.db-wal");

    private static Path preparePrePopulatedDirectory() {
        try {
            Path dir = Path.of("build/test-data/sqlite-it").toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("stale-before-boot.db"), "stale-sqlite-artifact", StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("stale-before-boot.db-wal"), "stale-wal-artifact", StandardCharsets.UTF_8);
            return dir;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Override
    protected DatabaseEngine expectedEngine() {
        return DatabaseEngine.SQLITE;
    }

    @Override
    protected Path expectedDbDirectory() {
        return DB_DIR;
    }

    @Test
    void wipedStalePreStartupSqliteArtifactsAndCreatedFreshDatabaseFile() {
        assertThat(Files.exists(STALE_DB_MARKER)).isFalse();
        assertThat(Files.exists(STALE_WAL_MARKER)).isFalse();
        assertThat(Files.exists(DB_DIR.resolve("store.db"))).isTrue();
    }
}
