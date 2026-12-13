package com.example.aotcache.launcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseAndEnvironmentHelpersTest {

    @TempDir
    Path tempDir;

    @Test
    void portAllocatorReturnsBindableLoopbackPort() throws IOException {
        int port1 = PortAllocator.allocateAvailablePort();
        int port2 = PortAllocator.allocateAvailablePort();

        assertThat(port1).isBetween(1, 65535);
        assertThat(port2).isBetween(1, 65535);

        try (ServerSocket verifyBind = new ServerSocket()) {
            verifyBind.setReuseAddress(true);
            verifyBind.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port1));
            assertThat(verifyBind.isBound()).isTrue();
        }
    }

    @Test
    void databaseDirectoryManagerAllocatesAndCleansH2AndSqliteFiles() throws IOException {
        Path isolatedH2 = DatabaseDirectoryManager.allocateIsolatedDirectory(tempDir, DatabaseEngine.H2);
        Path isolatedSqlite = DatabaseDirectoryManager.allocateIsolatedDirectory(tempDir, DatabaseEngine.SQLITE);

        assertThat(isolatedH2).exists().isDirectory();
        assertThat(isolatedSqlite).exists().isDirectory();
        assertThat(isolatedH2).isNotEqualTo(isolatedSqlite);
        assertThat(isolatedH2.getFileName().toString()).startsWith("h2-run-");
        assertThat(isolatedSqlite.getFileName().toString()).startsWith("sqlite-run-");

        // Populate stale H2 & SQLite database files plus a non-DB README file
        Files.writeString(isolatedSqlite.resolve("store.db"), "sqlite-main");
        Files.writeString(isolatedSqlite.resolve("store.db-wal"), "sqlite-wal");
        Files.writeString(isolatedSqlite.resolve("store.db-shm"), "sqlite-shm");
        Files.writeString(isolatedSqlite.resolve("store.mv.db"), "h2-mv");
        Files.writeString(isolatedSqlite.resolve("store.trace.db"), "h2-trace");
        Path keepFile = Files.writeString(isolatedSqlite.resolve("keep.txt"), "metadata");

        DatabaseDirectoryManager.cleanDatabaseFilesOnly(isolatedSqlite);
        assertThat(isolatedSqlite.resolve("store.db")).doesNotExist();
        assertThat(isolatedSqlite.resolve("store.db-wal")).doesNotExist();
        assertThat(isolatedSqlite.resolve("store.db-shm")).doesNotExist();
        assertThat(isolatedSqlite.resolve("store.mv.db")).doesNotExist();
        assertThat(isolatedSqlite.resolve("store.trace.db")).doesNotExist();
        assertThat(keepFile).exists();

        // prepareCleanDirectory wipes everything and recreates an empty directory
        DatabaseDirectoryManager.prepareCleanDirectory(isolatedSqlite);
        assertThat(isolatedSqlite).exists().isEmptyDirectory();

        // deleteRecursively removes directory completely
        Files.writeString(isolatedSqlite.resolve("nested.db"), "data");
        DatabaseDirectoryManager.deleteRecursively(isolatedSqlite);
        assertThat(isolatedSqlite).doesNotExist();
    }

    @Test
    void javaExecutableResolverPrioritizesExplicitLauncherPropertyThenJavaHome() throws IOException {
        Path fakePropJava = Files.writeString(tempDir.resolve("custom-java"), "bin");
        Path fakeHomeDir = tempDir.resolve("jdk-27");
        Files.createDirectories(fakeHomeDir.resolve("bin"));
        Path fakeHomeJava = Files.writeString(fakeHomeDir.resolve("bin").resolve("java"), "bin");

        Path resolvedFromProp = JavaExecutableResolver.resolve(
                Map.of(JavaExecutableResolver.JAVA_EXECUTABLE_PROPERTY, fakePropJava.toString()),
                Map.of("JAVA_HOME", fakeHomeDir.toString()),
                Optional.empty()
        );
        assertThat(resolvedFromProp).isEqualTo(fakePropJava.toAbsolutePath().normalize());

        Path resolvedFromEnv = JavaExecutableResolver.resolve(
                Map.of(),
                Map.of("JAVA_HOME", fakeHomeDir.toString()),
                Optional.empty()
        );
        assertThat(resolvedFromEnv).isEqualTo(fakeHomeJava.toAbsolutePath().normalize());

        Path defaultJava = JavaExecutableResolver.resolveDefault();
        assertThat(defaultJava).isRegularFile();
    }
}
