package com.example.aotcache.benchmark;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AotModeAndConfigTest {

    @Test
    void parsesAllSupportedModesCaseInsensitively() {
        assertThat(AotMode.parse("false")).isEqualTo(AotMode.FALSE);
        assertThat(AotMode.parse("FALSE")).isEqualTo(AotMode.FALSE);
        assertThat(AotMode.parse(" true ")).isEqualTo(AotMode.TRUE);
        assertThat(AotMode.parse("Compare")).isEqualTo(AotMode.COMPARE);

        assertThat(AotMode.FALSE.runsBaseline()).isTrue();
        assertThat(AotMode.FALSE.runsAotCache()).isFalse();

        assertThat(AotMode.TRUE.runsBaseline()).isFalse();
        assertThat(AotMode.TRUE.runsAotCache()).isTrue();

        assertThat(AotMode.COMPARE.runsBaseline()).isTrue();
        assertThat(AotMode.COMPARE.runsAotCache()).isTrue();
    }

    @Test
    void rejectsNullBlankOrUnknownAotMode() {
        assertThatThrownBy(() -> AotMode.parse(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AotMode.parse("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AotMode.parse("invalid-mode"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid-mode");
    }

    @Test
    void parsesPropertiesAndBuildsStoreJarCommandWithAndWithoutAotCache(@TempDir Path tempDir) throws IOException {
        Path jarFile = Files.writeString(tempDir.resolve("store-app.jar"), "fake-jar");
        Path aotFile = Files.writeString(tempDir.resolve("store-app.aot"), "fake-aot");
        Path reportDir = tempDir.resolve("reports/perf");
        Path dataDir = tempDir.resolve("data");

        Properties props = new Properties();
        props.setProperty(BenchmarkConfig.PROP_STORE_APP_JAR, jarFile.toString());
        props.setProperty(BenchmarkConfig.PROP_AOT_CACHE_MODE, "compare");
        props.setProperty(BenchmarkConfig.PROP_AOT_CACHE_FILE, aotFile.toString());
        props.setProperty(BenchmarkConfig.PROP_PERF_REPORT_DIR, reportDir.toString());
        props.setProperty(BenchmarkConfig.PROP_PERF_REQUESTS, "75");
        props.setProperty(BenchmarkConfig.PROP_PERF_SEED, "42");
        props.setProperty(BenchmarkConfig.PROP_MOVING_AVG_WINDOW, "5");
        props.setProperty(BenchmarkConfig.PROP_POLL_INTERVAL_MS, "2");

        BenchmarkConfig config = BenchmarkConfig.fromProperties(props, true);
        assertThat(config.aotMode()).isEqualTo(AotMode.COMPARE);
        assertThat(config.storeAppJar()).isEqualTo(jarFile.toAbsolutePath().normalize());
        assertThat(config.aotCacheFile()).isEqualTo(aotFile.toAbsolutePath().normalize());
        assertThat(config.reportDir()).isEqualTo(reportDir.toAbsolutePath().normalize());
        assertThat(config.requestCount()).isEqualTo(75);
        assertThat(config.seed()).isEqualTo(42L);
        assertThat(config.movingAverageWindow()).isEqualTo(5);
        assertThat(config.pollInterval()).isEqualTo(Duration.ofMillis(2));

        List<String> baselineCmd = StoreJarProcessLauncher.buildCommand(config, false, 18080, dataDir);
        assertThat(baselineCmd)
                .doesNotContain("-XX:AOTMode=required")
                .doesNotContain("-XX:AOTCache=" + aotFile.toAbsolutePath())
                .contains("-jar", jarFile.toAbsolutePath().toString(), "--server.port=18080");

        List<String> aotCmd = StoreJarProcessLauncher.buildCommand(config, true, 18081, dataDir);
        assertThat(aotCmd)
                .contains("-XX:AOTMode=required")
                .contains("-XX:AOTCache=" + aotFile.toAbsolutePath())
                .contains("-jar", jarFile.toAbsolutePath().toString(), "--server.port=18081");
    }

    @Test
    void requiresAotCacheFileWhenModeRunsAotCache(@TempDir Path tempDir) throws IOException {
        Path jarFile = Files.writeString(tempDir.resolve("store-app.jar"), "fake-jar");

        Properties falseModeProps = new Properties();
        falseModeProps.setProperty(BenchmarkConfig.PROP_STORE_APP_JAR, jarFile.toString());
        falseModeProps.setProperty(BenchmarkConfig.PROP_AOT_CACHE_MODE, "false");
        BenchmarkConfig baselineOnly = BenchmarkConfig.fromProperties(falseModeProps, true);
        assertThat(baselineOnly.aotMode()).isEqualTo(AotMode.FALSE);
        assertThat(baselineOnly.aotCacheFile()).isNull();

        Properties compareMissingAotProps = new Properties();
        compareMissingAotProps.setProperty(BenchmarkConfig.PROP_STORE_APP_JAR, jarFile.toString());
        compareMissingAotProps.setProperty(BenchmarkConfig.PROP_AOT_CACHE_MODE, "compare");
        assertThatThrownBy(() -> BenchmarkConfig.fromProperties(compareMissingAotProps, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(BenchmarkConfig.PROP_AOT_CACHE_FILE);
    }
}
