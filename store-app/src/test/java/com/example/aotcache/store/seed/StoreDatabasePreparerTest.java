package com.example.aotcache.store.seed;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreDatabasePreparerTest {

    @TempDir
    Path tempDir;

    @Test
    void isZeroInstanceUtilityEnum() {
        assertThat(StoreDatabasePreparer.class.isEnum()).isTrue();
        assertThat(StoreDatabasePreparer.values()).isEmpty();
    }

    @Test
    void cleanDatabaseDirectoryWipesExistingFilesAndNestedDirectories() throws IOException {
        Path rootFile = tempDir.resolve("retail.mv.db");
        Path nestedDir = Files.createDirectories(tempDir.resolve("nested"));
        Path nestedFile = nestedDir.resolve("retail.trace.db");
        Files.writeString(rootFile, "OLD", StandardCharsets.UTF_8);
        Files.writeString(nestedFile, "OLD_TRACE", StandardCharsets.UTF_8);

        StoreDatabasePreparer.cleanDatabaseDirectory(tempDir);

        assertThat(Files.isDirectory(tempDir)).isTrue();
        assertThat(Files.exists(rootFile)).isFalse();
        assertThat(Files.exists(nestedDir)).isFalse();
    }

    @Test
    void resolveTargetDirectorySupportsBothStoreDbDirAndStoreDataDirCliArgs() {
        Path expectedDb = tempDir.resolve("custom-db").toAbsolutePath().normalize();
        assertThat(StoreDatabasePreparer.resolveTargetDirectory(
                        new String[] {"--prepare-db", "--store.db.dir=" + expectedDb}))
                .isEqualTo(expectedDb);

        Path expectedData = tempDir.resolve("bench-data").toAbsolutePath().normalize();
        assertThat(StoreDatabasePreparer.resolveTargetDirectory(
                        new String[] {"--prepare-db", "--store.data.dir=" + expectedData}))
                .isEqualTo(expectedData);
    }
}
