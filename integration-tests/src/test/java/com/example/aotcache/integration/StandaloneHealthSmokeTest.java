package com.example.aotcache.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.client.StoreApiClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StandaloneHealthSmokeTest {
    @TempDir
    Path parent;

    @Test
    void packagedApplicationsPrepareDatabaseAndServeHealth() throws Exception {
        var java = System.getProperty("java.executable");
        var setup = StandaloneStore.jarCommand(java, System.getProperty("store.db.setup.jar"));
        var server = StandaloneStore.jarCommand(java, System.getProperty("store.app.jar"));
        Path directory;
        long serverPid;
        try (var store = StandaloneStore.start(parent, setup, server, Duration.ofSeconds(90), Duration.ofSeconds(90));
                var client = new StoreApiClient(store.baseUri())) {
            directory = store.directory();
            serverPid = store.serverPid();
            var health = client.checkHealth();
            assertThat(health.statusCode()).isEqualTo(200);
            assertThat(health.body()).get().extracting("status").isEqualTo("UP");
        }
        assertThat(Files.exists(directory)).isFalse();
        assertThat(ProcessHandle.of(serverPid).map(ProcessHandle::isAlive).orElse(false)).isFalse();
    }
}
