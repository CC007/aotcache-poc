package com.example.aotcache.benchmark;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreJarProcessLauncherTest {
    @TempDir
    Path tempDir;

    @Test
    void eachPreparationCreatesEquivalentFreshFixturesBeforeServerLaunch() throws Exception {
        var launcher = new StoreJarProcessLauncher(setupJar(), Duration.ofSeconds(60), tempDir);
        var config = config(BenchmarkConfig.currentJavaExecutable());
        Path firstDir;
        List<String> firstProducts;
        try (var first = launcher.prepare(config, false)) {
            firstDir = onlyTrialDir();
            firstProducts = products(firstDir.resolve("data"));
            assertThat(firstProducts).hasSize(250);
            assertThat(firstProducts).anyMatch(value -> value.contains("SKU-HOT-001"));
            Files.writeString(firstDir.resolve("data/extra-marker"), "mutated");
        }
        assertThat(firstDir).doesNotExist();
        try (var second = launcher.prepare(config, false)) {
            var secondDir = onlyTrialDir();
            assertThat(secondDir).isNotEqualTo(firstDir);
            assertThat(secondDir.resolve("data/extra-marker")).doesNotExist();
            assertThat(products(secondDir.resolve("data"))).isEqualTo(firstProducts);
        }
        assertNoTrials();
    }

    @Test
    void serverCommandUsesPreparedDatabaseDirectory() {
        var dataDir = tempDir.resolve("data");
        assertThat(StoreJarProcessLauncher.buildCommand(config(BenchmarkConfig.currentJavaExecutable()), false, 1234, dataDir))
                .contains("--store.db.dir=" + dataDir.toAbsolutePath())
                .noneMatch(arg -> arg.startsWith("--store.data.dir="));
    }

    @Test
    void setupFailureReportsOutputAndCleansTrial() throws Exception {
        var launcher = new StoreJarProcessLauncher(tempDir.resolve("missing.jar"), Duration.ofSeconds(10), tempDir);
        assertThatThrownBy(() -> launcher.prepare(config(BenchmarkConfig.currentJavaExecutable()), false))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Database setup failed with exit code")
                .hasMessageContaining("missing.jar");
        assertNoTrials();
    }

    @Test
    void setupTimeoutTerminatesChildAndCleansTrial() throws Exception {
        var jar = fakeSetupJar();
        var launcher = new StoreJarProcessLauncher(jar, Duration.ofSeconds(2), tempDir);
        assertThatThrownBy(() -> launcher.prepare(config(BenchmarkConfig.currentJavaExecutable()), false))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Database setup timed out")
                .hasMessageContaining("fake setup running");
        assertChildStopped();
        assertNoTrials();
    }

    @Test
    void interruptingSetupTerminatesChildAndCleansTrial() throws Exception {
        var jar = fakeSetupJar();
        var launcher = new StoreJarProcessLauncher(jar, Duration.ofSeconds(30), tempDir);
        var failure = new AtomicReference<Throwable>();
        var thread = new Thread(() -> {
            try {
                launcher.prepare(config(BenchmarkConfig.currentJavaExecutable()), false);
            } catch (Throwable ex) {
                failure.set(ex);
            }
        });
        thread.start();
        try {
            var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!Files.exists(tempDir.resolve("child.pid")) && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertThat(tempDir.resolve("child.pid")).exists();
        } finally {
            thread.interrupt();
            thread.join(10_000);
        }
        assertThat(thread.isAlive()).isFalse();
        assertThat(failure.get()).isInstanceOf(InterruptedException.class);
        assertChildStopped();
        assertNoTrials();
    }

    private Path fakeSetupJar() throws IOException {
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, FakeSetupProcess.class.getName());
        var classFile = FakeSetupProcess.class.getSimpleName() + ".class";
        var jar = tempDir.resolve("fake-setup.jar");
        try (var out = new JarOutputStream(Files.newOutputStream(jar), manifest);
             var in = FakeSetupProcess.class.getResourceAsStream(classFile)) {
            out.putNextEntry(new JarEntry(FakeSetupProcess.class.getName().replace('.', '/') + ".class"));
            in.transferTo(out);
            out.closeEntry();
        }
        return jar;
    }

    private void assertChildStopped() throws IOException {
        var pidFile = tempDir.resolve("child.pid");
        var pid = Long.parseLong(Files.readString(pidFile));
        assertThat(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)).isFalse();
        Files.delete(pidFile);
        Files.delete(tempDir.resolve("fake-setup.jar"));
    }

    private Path onlyTrialDir() throws IOException {
        try (var paths = Files.list(tempDir)) {
            return paths.filter(Files::isDirectory).findFirst().orElseThrow();
        }
    }

    private void assertNoTrials() throws IOException {
        try (var paths = Files.list(tempDir)) {
            assertThat(paths.toList()).isEmpty();
        }
    }

    private static Path setupJar() {
        return Path.of(System.getProperty("store.db.setup.jar"));
    }

    private BenchmarkConfig config(Path java) {
        return new BenchmarkConfig(tempDir.resolve("app.jar"), AotMode.FALSE, null, tempDir.resolve("reports"),
                0, 1, 1, Duration.ofMillis(10), Duration.ofSeconds(10), Duration.ofSeconds(1), java, List.of());
    }

    private static List<String> products(Path dataDir) throws Exception {
        var products = new ArrayList<String>();
        try (var connection = DriverManager.getConnection("jdbc:h2:file:" + dataDir.resolve("retail"), "sa", "");
             var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT sku, name, unit_price, status FROM products ORDER BY sku")) {
            while (rows.next()) {
                products.add(rows.getString(1) + ":" + rows.getString(2) + ":" + rows.getString(3) + ":" + rows.getString(4));
            }
        }
        return products;
    }
}
