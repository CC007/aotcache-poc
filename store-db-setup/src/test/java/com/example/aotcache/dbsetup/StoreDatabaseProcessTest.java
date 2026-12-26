package com.example.aotcache.dbsetup;

import com.example.aotcache.store.repository.ProductRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.h2JdbcUrl;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.openH2ValidateContext;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.TOTAL_PRODUCT_COUNT;
import static org.assertj.core.api.Assertions.assertThat;

class StoreDatabaseProcessTest {
    @Test
    void standaloneSetupReplacesCorruptDatabaseBeforeOpeningConnection(@TempDir Path temp) throws Exception {
        var db = Files.createDirectory(temp.resolve("database"));
        Files.writeString(db.resolve("retail.mv.db"), "not an H2 database");
        var unrelated = Files.writeString(db.resolve("notes.txt"), "keep");
        var log = temp.resolve("setup.log");
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var jar = Path.of("build", "libs", "store-db-setup.jar").toAbsolutePath();
        var process = new ProcessBuilder(java.toString(), "-jar", jar.toString(),
                "--store.db.dir=" + db)
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        try {
            assertThat(process.waitFor(90, TimeUnit.SECONDS)).as("setup process timed out").isTrue();
            assertThat(process.exitValue()).as(Files.readString(log)).isZero();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor();
            }
        }
        assertThat(Files.readString(unrelated)).isEqualTo("keep");
        try (var context = openH2ValidateContext(h2JdbcUrl(db))) {
            assertThat(context.getBean(ProductRepository.class).count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        }
    }
}
