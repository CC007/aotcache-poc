package com.example.aotcache.store.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreDatabaseCleanerListenerTest {

    @TempDir
    Path tempDir;

    @Test
    void preservesExistingFilesWhenCleanOnStartupIsFalse() throws IOException {
        assertThat(StoreDatabaseCleanerListener.class.isEnum()).isTrue();
        assertThat(StoreDatabaseCleanerListener.values()).isEmpty();

        Path existingFile = tempDir.resolve("existing.mv.db");
        Files.writeString(existingFile, "KEEP_ME", StandardCharsets.UTF_8);

        StoreDatabaseCleanerListener.cleanDirectoryIfConfigured(tempDir, false);

        assertThat(Files.exists(existingFile)).isTrue();
        assertThat(Files.readString(existingFile)).isEqualTo("KEEP_ME");
    }

    @Test
    void wipesExistingFilesAndNestedDirectoriesWhenCleanOnStartupIsTrue() throws IOException {
        Path rootFile = tempDir.resolve("retail.mv.db");
        Path nestedDir = Files.createDirectories(tempDir.resolve("nested"));
        Path nestedFile = nestedDir.resolve("retail.trace.db");
        Files.writeString(rootFile, "OLD", StandardCharsets.UTF_8);
        Files.writeString(nestedFile, "OLD_TRACE", StandardCharsets.UTF_8);

        StoreDatabaseCleanerListener.cleanDirectoryIfConfigured(tempDir, true);

        assertThat(Files.isDirectory(tempDir)).isTrue();
        assertThat(Files.exists(rootFile)).isFalse();
        assertThat(Files.exists(nestedDir)).isFalse();
    }

    @Test
    void localhostFilterAllowsLoopbackAndBlocksRemoteAddresses() {
        assertThat(LocalhostShutdownFilterConfig.isLoopback("127.0.0.1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("::1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("0:0:0:0:0:0:0:1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("203.0.113.42")).isFalse();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("")).isFalse();
        assertThat(LocalhostShutdownFilterConfig.isLoopback(null)).isFalse();
    }
}
