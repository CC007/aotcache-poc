package com.example.aotcache.store.config;

import com.example.aotcache.store.contract.DatabaseEngine;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class StoreRuntimeMetadata {

    private final Instant startedAt;
    private final long startedAtEpochMs;
    private final long startedAtNanos;
    private final DatabaseEngine databaseEngine;
    private final Path databaseDirectory;
    private final Path databaseFilePath;
    private final List<String> jvmInputArguments;
    private final List<String> jvmAotFlags;

    public StoreRuntimeMetadata(Environment environment) {
        this.startedAt = Instant.now();
        this.startedAtEpochMs = this.startedAt.toEpochMilli();
        this.startedAtNanos = System.nanoTime();

        String engineStr = environment.getProperty(
                CleanFileDatabaseInitializer.PROP_RESOLVED_DB_ENGINE,
                environment.getProperty(CleanFileDatabaseInitializer.PROP_DB_ENGINE, "h2"));
        this.databaseEngine = DatabaseEngine.fromValue(engineStr);

        String dirStr = environment.getProperty(
                CleanFileDatabaseInitializer.PROP_RESOLVED_DB_DIR,
                "build/data/" + this.databaseEngine.id());
        this.databaseDirectory = Path.of(dirStr).toAbsolutePath().normalize();

        String fileStr = environment.getProperty(
                CleanFileDatabaseInitializer.PROP_RESOLVED_DB_FILE,
                this.databaseEngine == DatabaseEngine.H2
                        ? this.databaseDirectory.resolve("store.mv.db").toString()
                        : this.databaseDirectory.resolve("store.db").toString());
        this.databaseFilePath = Path.of(fileStr).toAbsolutePath().normalize();

        List<String> inputArgs = List.copyOf(ManagementFactory.getRuntimeMXBean().getInputArguments());
        this.jvmInputArguments = inputArgs;
        this.jvmAotFlags = inputArgs.stream()
                .filter(arg -> arg.contains("AOT") || arg.contains("CDS") || arg.contains("Archive"))
                .toList();
    }

    public Instant startedAt() {
        return startedAt;
    }

    public long startedAtEpochMs() {
        return startedAtEpochMs;
    }

    public long startedAtNanos() {
        return startedAtNanos;
    }

    public long uptimeMs() {
        return Math.max(0L, (System.nanoTime() - startedAtNanos) / 1_000_000L);
    }

    public DatabaseEngine databaseEngine() {
        return databaseEngine;
    }

    public Path databaseDirectory() {
        return databaseDirectory;
    }

    public Path databaseFilePath() {
        return databaseFilePath;
    }

    public List<String> jvmInputArguments() {
        return jvmInputArguments;
    }

    public List<String> jvmAotFlags() {
        return jvmAotFlags;
    }
}
