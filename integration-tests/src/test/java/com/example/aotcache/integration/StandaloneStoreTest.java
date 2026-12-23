package com.example.aotcache.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StandaloneStoreTest {
    private static final Duration SETUP_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(3);

    @TempDir
    Path parent;

    @Test
    void setupFailureIncludesOutputAndCleansDirectory() throws Exception {
        assertThatThrownBy(() -> StandaloneStore.start(parent, fixture("failure"), fixture("exit"),
                SETUP_TIMEOUT, STARTUP_TIMEOUT))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Database setup exited with code 23")
                .hasMessageContaining("intentional setup failure");
        assertParentEmpty();
    }

    @Test
    void childExitIncludesOutputAndCleansDirectory() throws Exception {
        assertThatThrownBy(() -> StandaloneStore.start(parent, fixture("success"), fixture("exit"),
                SETUP_TIMEOUT, STARTUP_TIMEOUT))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Server exited with code 42")
                .hasMessageContaining("intentional server exit");
        assertParentEmpty();
    }

    @Test
    void startupTimeoutTerminatesChildAndCleansDirectory() throws Exception {
        var pidFile = parent.resolveSibling(parent.getFileName() + "-server.pid");
        try {
            assertThatThrownBy(() -> StandaloneStore.start(parent, fixture("success"), fixture("hang", pidFile.toString()),
                    SETUP_TIMEOUT, STARTUP_TIMEOUT))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("Server startup timed out")
                    .hasMessageContaining("waiting indefinitely");
            var pid = Long.parseLong(Files.readString(pidFile));
            assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).isFalse();
            assertParentEmpty();
        } finally {
            Files.deleteIfExists(pidFile);
        }
    }

    @Test
    void setupTimeoutTerminatesChildAndCleansDirectory() throws Exception {
        var pidFile = parent.resolveSibling(parent.getFileName() + "-setup.pid");
        try {
            assertThatThrownBy(() -> StandaloneStore.start(parent, fixture("hang", pidFile.toString()), fixture("exit"),
                    STARTUP_TIMEOUT, STARTUP_TIMEOUT))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("Database setup timed out")
                    .hasMessageContaining("waiting indefinitely");
            var pid = Long.parseLong(Files.readString(pidFile));
            assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).isFalse();
            assertParentEmpty();
        } finally {
            Files.deleteIfExists(pidFile);
        }
    }

    private void assertParentEmpty() throws IOException {
        try (var paths = Files.list(parent)) {
            assertThat(paths).isEmpty();
        }
    }

    private static List<String> fixture(String mode, String... args) {
        var command = new ArrayList<>(List.of(System.getProperty("java.executable"), "-cp",
                System.getProperty("java.class.path"), ChildFixture.class.getName(), mode));
        command.addAll(List.of(args));
        return command;
    }
}
