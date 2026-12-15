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
            "app.db.engine=h2",
            "app.db.dir=build/test-data/h2-it"
        }
)
class H2StoreApiIntegrationTest extends AbstractStoreApiIntegrationTest {

    private static final Path DB_DIR = preparePrePopulatedDirectory();
    private static final Path STALE_MARKER = DB_DIR.resolve("stale-before-boot.mv.db");

    private static Path preparePrePopulatedDirectory() {
        try {
            Path dir = Path.of("build/test-data/h2-it").toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("stale-before-boot.mv.db"), "stale-h2-artifact", StandardCharsets.UTF_8);
            return dir;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Override
    protected DatabaseEngine expectedEngine() {
        return DatabaseEngine.H2;
    }

    @Override
    protected Path expectedDbDirectory() {
        return DB_DIR;
    }

    @Test
    void wipedStalePreStartupH2ArtifactAndCreatedFreshDatabaseFile() {
        assertThat(Files.exists(STALE_MARKER)).isFalse();
        assertThat(Files.exists(DB_DIR.resolve("store.mv.db"))).isTrue();
    }
}
