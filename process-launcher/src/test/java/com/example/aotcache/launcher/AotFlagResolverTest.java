package com.example.aotcache.launcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AotFlagResolverTest {

    @TempDir
    Path tempDir;

    @Test
    void noneModeProducesNoAotFlagsAndForwardsDbEngineAndPort() throws IOException {
        Path fakeJava = Files.writeString(tempDir.resolve("java"), "bin");
        Path fakeJar = Files.writeString(tempDir.resolve("store-app.jar"), "jar");
        Path dbDir = tempDir.resolve("db-h2");

        LaunchConfig config = LaunchConfig.builder()
                .javaExecutable(fakeJava)
                .jarPath(fakeJar)
                .port(18080)
                .dbEngine(DatabaseEngine.H2)
                .dbDirectory(dbDir)
                .aotMode(AotMode.NONE)
                .extraJvmArgs(List.of("-Xmx256m"))
                .extraAppArgs(List.of("--spring.main.banner-mode=off"))
                .build();

        AotFlagResolver resolver = new AotFlagResolver(p -> true);
        AotCommandPlan plan = resolver.resolveCommandPlan(config, 18080);

        assertThat(plan.aotMode()).isEqualTo(AotMode.NONE);
        assertThat(plan.twoStepFallback()).isFalse();
        assertThat(plan.requiresPostExitCreateStep()).isFalse();
        assertThat(plan.postExitCreateCommand()).isEmpty();
        assertThat(plan.primaryCommand()).containsExactly(
                fakeJava.toAbsolutePath().normalize().toString(),
                "-Xmx256m",
                "-jar",
                fakeJar.toAbsolutePath().normalize().toString(),
                "--server.port=18080",
                "--app.db.engine=h2",
                "--app.db.dir=" + dbDir.toAbsolutePath().normalize(),
                "--spring.main.banner-mode=off"
        );
    }

    @Test
    void createCacheUsesSingleStepAotCacheOutputWhenSupportedAndDeletesStaleCache() throws IOException {
        Path fakeJava = Files.writeString(tempDir.resolve("java"), "bin");
        Path fakeJar = Files.writeString(tempDir.resolve("store-app.jar"), "jar");
        Path aotFile = tempDir.resolve("nested/aot/store-app-sqlite.aot");
        Files.createDirectories(aotFile.getParent());
        Files.writeString(aotFile, "stale-cache-bytes", StandardCharsets.UTF_8);
        assertThat(Files.exists(aotFile)).isTrue();

        LaunchConfig config = LaunchConfig.builder()
                .javaExecutable(fakeJava)
                .jarPath(fakeJar)
                .port(18081)
                .dbEngine("sqlite")
                .dbDirectory(tempDir.resolve("db-sqlite"))
                .aotMode(AotMode.CREATE_CACHE)
                .aotCacheFile(aotFile)
                .build();

        AotFlagResolver resolver = new AotFlagResolver(p -> true);
        AotCommandPlan plan = resolver.resolveCommandPlan(config, 18081);

        // Stale cache must be deleted before training begins
        assertThat(Files.exists(aotFile)).isFalse();
        assertThat(Files.isDirectory(aotFile.getParent())).isTrue();

        assertThat(plan.aotMode()).isEqualTo(AotMode.CREATE_CACHE);
        assertThat(plan.twoStepFallback()).isFalse();
        assertThat(plan.requiresPostExitCreateStep()).isFalse();
        assertThat(plan.primaryCommand()).contains(
                "-XX:AOTCacheOutput=" + aotFile.toAbsolutePath().normalize(),
                "-jar",
                "--app.db.engine=sqlite"
        );
    }

    @Test
    void createCacheFallsBackToTwoStepRecordAndCreateWhenAotCacheOutputUnsupported() throws IOException {
        Path fakeJava = Files.writeString(tempDir.resolve("java"), "bin");
        Path fakeJar = Files.writeString(tempDir.resolve("store-app.jar"), "jar");
        Path aotFile = tempDir.resolve("aot/store-app-h2.aot");
        Path expectedConfFile = tempDir.resolve("aot/store-app-h2.aotconf").toAbsolutePath().normalize();

        LaunchConfig config = LaunchConfig.builder()
                .javaExecutable(fakeJava)
                .jarPath(fakeJar)
                .port(18082)
                .dbEngine(DatabaseEngine.H2)
                .dbDirectory(tempDir.resolve("db-h2"))
                .aotMode(AotMode.CREATE_CACHE)
                .aotCacheFile(aotFile)
                .extraJvmArgs(List.of("-Dnet.bytebuddy.experimental=true"))
                .build();

        AotFlagResolver resolver = new AotFlagResolver(p -> false);
        AotCommandPlan plan = resolver.resolveCommandPlan(config, 18082);

        assertThat(plan.aotMode()).isEqualTo(AotMode.CREATE_CACHE);
        assertThat(plan.twoStepFallback()).isTrue();
        assertThat(plan.requiresPostExitCreateStep()).isTrue();

        assertThat(plan.primaryCommand()).containsExactly(
                fakeJava.toAbsolutePath().normalize().toString(),
                "-XX:AOTMode=record",
                "-XX:AOTConfiguration=" + expectedConfFile,
                "-Dnet.bytebuddy.experimental=true",
                "-jar",
                fakeJar.toAbsolutePath().normalize().toString(),
                "--server.port=18082",
                "--app.db.engine=h2",
                "--app.db.dir=" + tempDir.resolve("db-h2").toAbsolutePath().normalize()
        );

        assertThat(plan.postExitCreateCommand()).containsExactly(
                fakeJava.toAbsolutePath().normalize().toString(),
                "-XX:AOTMode=create",
                "-XX:AOTConfiguration=" + expectedConfFile,
                "-XX:AOTCache=" + aotFile.toAbsolutePath().normalize(),
                "-Dnet.bytebuddy.experimental=true",
                "-jar",
                fakeJar.toAbsolutePath().normalize().toString()
        );
    }

    @Test
    void useCacheValidatesNonEmptyAotFileAndPassesAotCacheFlag() throws IOException {
        Path fakeJava = Files.writeString(tempDir.resolve("java"), "bin");
        Path fakeJar = Files.writeString(tempDir.resolve("store-app.jar"), "jar");
        Path missingAot = tempDir.resolve("missing.aot");
        Path emptyAot = Files.createFile(tempDir.resolve("empty.aot"));
        Path validAot = Files.writeString(tempDir.resolve("valid.aot"), "compiled-aot-data");

        AotFlagResolver resolver = new AotFlagResolver(p -> true);

        LaunchConfig missingConfig = LaunchConfig.builder()
                .javaExecutable(fakeJava)
                .jarPath(fakeJar)
                .port(18083)
                .dbDirectory(tempDir.resolve("db1"))
                .aotMode(AotMode.USE_CACHE)
                .aotCacheFile(missingAot)
                .build();
        assertThatThrownBy(() -> resolver.resolveCommandPlan(missingConfig, 18083))
                .isInstanceOf(ProcessLaunchException.class)
                .hasMessageContaining("does not exist");

        LaunchConfig emptyConfig = LaunchConfig.builder()
                .javaExecutable(fakeJava)
                .jarPath(fakeJar)
                .port(18083)
                .dbDirectory(tempDir.resolve("db2"))
                .aotMode(AotMode.USE_CACHE)
                .aotCacheFile(emptyAot)
                .build();
        assertThatThrownBy(() -> resolver.resolveCommandPlan(emptyConfig, 18083))
                .isInstanceOf(ProcessLaunchException.class)
                .hasMessageContaining("empty");

        LaunchConfig validConfig = LaunchConfig.builder()
                .javaExecutable(fakeJava)
                .jarPath(fakeJar)
                .port(18083)
                .dbEngine(DatabaseEngine.SQLITE)
                .dbDirectory(tempDir.resolve("db3"))
                .aotMode(AotMode.USE_CACHE)
                .aotCacheFile(validAot)
                .build();
        AotCommandPlan plan = resolver.resolveCommandPlan(validConfig, 18083);
        assertThat(plan.primaryCommand()).contains(
                "-XX:AOTCache=" + validAot.toAbsolutePath().normalize(),
                "--app.db.engine=sqlite"
        );
    }

    @Test
    void databaseEngineConvertsFromExternalEnumAndString() {
        enum ExternalDatabaseEngine { H2, SQLITE }

        assertThat(DatabaseEngine.fromEnum(ExternalDatabaseEngine.H2)).isEqualTo(DatabaseEngine.H2);
        assertThat(DatabaseEngine.fromEnum(ExternalDatabaseEngine.SQLITE)).isEqualTo(DatabaseEngine.SQLITE);
        assertThat(DatabaseEngine.fromString("H2").cliValue()).isEqualTo("h2");
        assertThat(DatabaseEngine.fromString("SQLite").cliValue()).isEqualTo("sqlite");
        assertThatThrownBy(() -> DatabaseEngine.fromString("postgres"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void probeEnforcesTimeoutBeforeReadingOutputWhenLauncherHangs() throws IOException {
        Path hangingLauncher = tempDir.resolve("hanging-java.sh");
        Files.writeString(
                hangingLauncher,
                "#!/usr/bin/env sh\necho \"partial-output-without-eof\"\nsleep 30\n",
                StandardCharsets.UTF_8
        );
        hangingLauncher.toFile().setExecutable(true);

        long t0 = System.nanoTime();
        boolean supported = AotFlagResolver.executeAotCacheOutputProbe(
                hangingLauncher, java.time.Duration.ofMillis(120));
        long elapsedMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);

        assertThat(supported).isFalse();
        assertThat(elapsedMillis).isLessThan(5_000L);
    }

    @Test
    void healthMetadataRecognizesApiContractFieldNames() {
        com.example.aotcache.contract.HealthMetadataResponse contractDto =
                new com.example.aotcache.contract.HealthMetadataResponse(
                        "UP",
                        1_700_000_000_000L,
                        987_654_321L,
                        1_700_000_000_050L,
                        com.example.aotcache.contract.DatabaseEngine.SQLITE,
                        "/tmp/store.db",
                        "27",
                        true,
                        List.of("-XX:AOTCache=/tmp/store-app-sqlite.aot")
                );

        String serializedJson;
        try {
            serializedJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(contractDto);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new AssertionError(e);
        }

        HealthMetadataResponse parsed = HealthMetadataResponse.fromJsonOrFallback(serializedJson);
        assertThat(parsed.status()).isEqualTo("UP");
        assertThat(parsed.startupEpochMillis()).isEqualTo(1_700_000_000_000L);
        assertThat(parsed.startupNanos()).isEqualTo(987_654_321L);
        assertThat(parsed.dbEngine()).isEqualTo("sqlite");
        assertThat(parsed.dbFilePath()).isEqualTo("/tmp/store.db");
        assertThat(parsed.jvmAotFlags()).containsExactly("-XX:AOTCache=/tmp/store-app-sqlite.aot");
    }
}
