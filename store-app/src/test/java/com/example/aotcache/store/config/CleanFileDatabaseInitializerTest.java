package com.example.aotcache.store.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;

class CleanFileDatabaseInitializerTest {

    @TempDir
    Path tempDir;

    @Test
    void wipesStaleDatabaseArtifactsAndPreservesUnrelatedFiles() throws IOException {
        Path dbDir = tempDir.resolve("stale-db");
        Files.createDirectories(dbDir);

        Path h2Mv = Files.writeString(dbDir.resolve("store.mv.db"), "stale-h2-mv", StandardCharsets.UTF_8);
        Path h2Trace = Files.writeString(dbDir.resolve("store.trace.db"), "stale-h2-trace", StandardCharsets.UTF_8);
        Path h2Lock = Files.writeString(dbDir.resolve("store.lock.db"), "stale-h2-lock", StandardCharsets.UTF_8);
        Path sqliteDb = Files.writeString(dbDir.resolve("store.db"), "stale-sqlite", StandardCharsets.UTF_8);
        Path sqliteWal = Files.writeString(dbDir.resolve("store.db-wal"), "stale-wal", StandardCharsets.UTF_8);
        Path sqliteShm = Files.writeString(dbDir.resolve("store.db-shm"), "stale-shm", StandardCharsets.UTF_8);
        Path unrelated = Files.writeString(dbDir.resolve("README.txt"), "keep-me", StandardCharsets.UTF_8);

        MockEnvironment env = new MockEnvironment()
                .withProperty("app.db.engine", "sqlite")
                .withProperty("app.db.dir", dbDir.toString());
        GenericApplicationContext ctx = new GenericApplicationContext();
        ctx.setEnvironment(env);

        new CleanFileDatabaseInitializer().initialize(ctx);

        assertThat(Files.exists(h2Mv)).isFalse();
        assertThat(Files.exists(h2Trace)).isFalse();
        assertThat(Files.exists(h2Lock)).isFalse();
        assertThat(Files.exists(sqliteDb)).isFalse();
        assertThat(Files.exists(sqliteWal)).isFalse();
        assertThat(Files.exists(sqliteShm)).isFalse();
        assertThat(Files.exists(unrelated)).isTrue();

        assertThat(env.getProperty("spring.datasource.driver-class-name")).isEqualTo("org.sqlite.JDBC");
        assertThat(env.getProperty("spring.jpa.database-platform"))
                .isEqualTo("org.hibernate.community.dialect.SQLiteDialect");
        assertThat(env.getProperty("spring.datasource.hikari.maximum-pool-size")).isEqualTo("1");
        assertThat(env.getProperty("spring.datasource.url"))
                .contains("jdbc:sqlite:")
                .contains("journal_mode=WAL")
                .contains("busy_timeout=5000");
    }

    @Test
    void configuresH2ByDefaultWithMultiConnectionPool() {
        Path dbDir = tempDir.resolve("h2-default");
        MockEnvironment env = new MockEnvironment()
                .withProperty("app.db.dir", dbDir.toString());
        GenericApplicationContext ctx = new GenericApplicationContext();
        ctx.setEnvironment(env);

        new CleanFileDatabaseInitializer().initialize(ctx);

        assertThat(Files.isDirectory(dbDir)).isTrue();
        assertThat(env.getProperty("spring.datasource.driver-class-name")).isEqualTo("org.h2.Driver");
        assertThat(env.getProperty("spring.jpa.database-platform")).isEqualTo("org.hibernate.dialect.H2Dialect");
        assertThat(env.getProperty("spring.datasource.url"))
                .contains("jdbc:h2:file:")
                .contains("AUTO_SERVER=FALSE")
                .contains("DB_CLOSE_ON_EXIT=FALSE");
    }

    @Test
    void localhostShutdownFilterAllowsLoopbackAndBlocksRemoteAddresses() {
        assertThat(LocalhostShutdownFilter.isLoopbackAddress("127.0.0.1")).isTrue();
        assertThat(LocalhostShutdownFilter.isLoopbackAddress("::1")).isTrue();
        assertThat(LocalhostShutdownFilter.isLoopbackAddress("[::1]")).isTrue();
        assertThat(LocalhostShutdownFilter.isLoopbackAddress("0:0:0:0:0:0:0:1")).isTrue();
        assertThat(LocalhostShutdownFilter.isLoopbackAddress("192.168.1.42")).isFalse();
        assertThat(LocalhostShutdownFilter.isLoopbackAddress("10.0.0.8")).isFalse();
    }
}
