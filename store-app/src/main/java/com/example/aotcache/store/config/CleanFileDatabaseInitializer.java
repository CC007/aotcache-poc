package com.example.aotcache.store.config;

import com.example.aotcache.store.contract.DatabaseEngine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

public class CleanFileDatabaseInitializer
        implements ApplicationContextInitializer<ConfigurableApplicationContext>, Ordered {

    private static final Logger log = LoggerFactory.getLogger(CleanFileDatabaseInitializer.class);

    public static final String PROPERTY_SOURCE_NAME = "cleanFileDatabaseDynamicProperties";
    public static final String PROP_DB_ENGINE = "app.db.engine";
    public static final String PROP_DB_DIR = "app.db.dir";
    public static final String PROP_RESOLVED_DB_ENGINE = "app.db.resolved-engine";
    public static final String PROP_RESOLVED_DB_DIR = "app.db.resolved-dir";
    public static final String PROP_RESOLVED_DB_FILE = "app.db.resolved-file";

    private static final List<String> DB_ARTIFACT_SUFFIXES = List.of(
            ".mv.db",
            ".trace.db",
            ".lock.db",
            ".db",
            "-wal",
            "-shm",
            "-journal"
    );

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        ConfigurableEnvironment env = applicationContext.getEnvironment();
        DatabaseEngine engine = resolveEngine(env);
        Path resolvedDir = resolveDatabaseDirectory(env, engine);

        wipeDatabaseArtifacts(resolvedDir);

        Path resolvedDbFile = switch (engine) {
            case H2 -> resolvedDir.resolve("store.mv.db").toAbsolutePath().normalize();
            case SQLITE -> resolvedDir.resolve("store.db").toAbsolutePath().normalize();
        };

        Map<String, Object> dynamicProps = buildDynamicProperties(engine, resolvedDir, resolvedDbFile);
        env.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, dynamicProps));

        log.info("Initialized clean {} file-backed database directory at {} (primary file: {})",
                engine.id(), resolvedDir, resolvedDbFile);
    }

    public static DatabaseEngine resolveEngine(ConfigurableEnvironment env) {
        String explicit = env.getProperty(PROP_DB_ENGINE);
        if (explicit != null && !explicit.isBlank()) {
            return DatabaseEngine.fromValue(explicit);
        }
        for (String profile : env.getActiveProfiles()) {
            String normalized = profile.trim().toLowerCase(Locale.ROOT);
            if ("sqlite".equals(normalized)) {
                return DatabaseEngine.SQLITE;
            }
            if ("h2".equals(normalized)) {
                return DatabaseEngine.H2;
            }
        }
        return DatabaseEngine.H2;
    }

    public static Path resolveDatabaseDirectory(ConfigurableEnvironment env, DatabaseEngine engine) {
        String configuredDir = env.getProperty(PROP_DB_DIR);
        if (configuredDir == null || configuredDir.isBlank()) {
            configuredDir = "build/data/" + engine.id();
        }
        return Path.of(configuredDir).toAbsolutePath().normalize();
    }

    public static void wipeDatabaseArtifacts(Path directory) {
        try {
            if (Files.exists(directory)) {
                try (Stream<Path> entries = Files.list(directory)) {
                    for (Path entry : entries.toList()) {
                        if (Files.isRegularFile(entry) && isDatabaseArtifact(entry.getFileName().toString())) {
                            Files.deleteIfExists(entry);
                        }
                    }
                }
            }
            Files.createDirectories(directory);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to prepare clean database directory: " + directory, ex);
        }
    }

    static boolean isDatabaseArtifact(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        for (String suffix : DB_ARTIFACT_SUFFIXES) {
            if (lower.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Object> buildDynamicProperties(
            DatabaseEngine engine,
            Path resolvedDir,
            Path resolvedDbFile
    ) {
        Map<String, Object> props = new LinkedHashMap<>();
        String normalizedDir = resolvedDir.toString().replace('\\', '/');

        props.put(PROP_RESOLVED_DB_ENGINE, engine.id());
        props.put(PROP_RESOLVED_DB_DIR, resolvedDir.toString());
        props.put(PROP_RESOLVED_DB_FILE, resolvedDbFile.toString());
        props.put("spring.jpa.hibernate.ddl-auto", "create");
        props.put("spring.jpa.open-in-view", "false");

        if (engine == DatabaseEngine.H2) {
            String h2BasePath = normalizedDir + "/store";
            props.put("spring.datasource.url",
                    "jdbc:h2:file:" + h2BasePath + ";AUTO_SERVER=FALSE;DB_CLOSE_ON_EXIT=FALSE");
            props.put("spring.datasource.driver-class-name", "org.h2.Driver");
            props.put("spring.datasource.username", "sa");
            props.put("spring.datasource.password", "");
            props.put("spring.jpa.database-platform", "org.hibernate.dialect.H2Dialect");
            props.put("spring.datasource.hikari.maximum-pool-size", 8);
            props.put("spring.datasource.hikari.minimum-idle", 2);
            props.put("spring.datasource.hikari.pool-name", "store-h2-pool");
        } else {
            String sqliteFilePath = normalizedDir + "/store.db";
            props.put("spring.datasource.url",
                    "jdbc:sqlite:" + sqliteFilePath + "?journal_mode=WAL&busy_timeout=5000&synchronous=NORMAL");
            props.put("spring.datasource.driver-class-name", "org.sqlite.JDBC");
            props.put("spring.datasource.username", "");
            props.put("spring.datasource.password", "");
            props.put("spring.jpa.database-platform", "org.hibernate.community.dialect.SQLiteDialect");
            props.put("spring.datasource.hikari.maximum-pool-size", 1);
            props.put("spring.datasource.hikari.minimum-idle", 1);
            props.put("spring.datasource.hikari.connection-timeout", 30_000);
            props.put("spring.datasource.hikari.pool-name", "store-sqlite-pool");
        }

        return props;
    }
}
