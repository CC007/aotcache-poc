package com.example.aotcache.dbsetup;

import java.nio.file.Path;

import static java.util.Objects.requireNonNull;

/**
 * Immutable datasource and filesystem configuration for {@link StoreDatabasePreparer}.
 */
public record StoreDatabaseConfig(
        Path dbDir,
        String jdbcUrl,
        String driverClassName,
        String username,
        String password) {

    public static final String DEFAULT_DB_DIR = "./build/data/store-db";
    public static final String DEFAULT_H2_DB_NAME = "retail";
    public static final String H2_DRIVER_CLASS_NAME = "org.h2.Driver";
    public static final String SQLITE_DRIVER_CLASS_NAME = "org.sqlite.JDBC";
    public static final String H2_DIALECT_CLASS_NAME = "org.hibernate.dialect.H2Dialect";
    public static final String SQLITE_DIALECT_CLASS_NAME = "org.hibernate.community.dialect.SQLiteDialect";
    public static final String DEFAULT_H2_USERNAME = "sa";
    public static final String DEFAULT_H2_PASSWORD = "";

    public StoreDatabaseConfig {
        requireNonNull(dbDir, "dbDir");
        dbDir = dbDir.toAbsolutePath().normalize();
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            throw new IllegalArgumentException("jdbcUrl must not be null or blank");
        }
        jdbcUrl = jdbcUrl.trim();
        if (driverClassName == null || driverClassName.isBlank()) {
            driverClassName = inferDriverClassName(jdbcUrl);
        } else {
            driverClassName = driverClassName.trim();
        }
        username = username == null ? "" : username;
        password = password == null ? "" : password;
    }

    /**
     * Builds the canonical file-backed H2 configuration matching {@code :store-app}'s default
     * {@code jdbc:h2:file:${store.db.dir}/retail;AUTO_SERVER=FALSE} datasource.
     */
    public static StoreDatabaseConfig forH2Directory(Path dbDir) {
        requireNonNull(dbDir, "dbDir");
        Path normalizedDir = dbDir.toAbsolutePath().normalize();
        Path dbFilePrefix = normalizedDir.resolve(DEFAULT_H2_DB_NAME);
        String jdbcUrl = "jdbc:h2:file:" + dbFilePrefix + ";AUTO_SERVER=FALSE";
        return new StoreDatabaseConfig(
                normalizedDir,
                jdbcUrl,
                H2_DRIVER_CLASS_NAME,
                DEFAULT_H2_USERNAME,
                DEFAULT_H2_PASSWORD);
    }

    /**
     * Builds a file-backed SQLite configuration inside {@code dbDir} using {@code retail.sqlite}.
     */
    public static StoreDatabaseConfig forSqliteDirectory(Path dbDir) {
        requireNonNull(dbDir, "dbDir");
        Path normalizedDir = dbDir.toAbsolutePath().normalize();
        return forSqliteFile(normalizedDir, normalizedDir.resolve("retail.sqlite"));
    }

    /**
     * Builds a file-backed SQLite configuration targeting {@code sqliteFile} while wiping {@code dbDir}.
     */
    public static StoreDatabaseConfig forSqliteFile(Path dbDir, Path sqliteFile) {
        requireNonNull(dbDir, "dbDir");
        requireNonNull(sqliteFile, "sqliteFile");
        Path normalizedDir = dbDir.toAbsolutePath().normalize();
        Path normalizedFile = sqliteFile.toAbsolutePath().normalize();
        return new StoreDatabaseConfig(
                normalizedDir,
                "jdbc:sqlite:" + normalizedFile,
                SQLITE_DRIVER_CLASS_NAME,
                "",
                "");
    }

    public boolean isSqlite() {
        return jdbcUrl.startsWith("jdbc:sqlite:");
    }

    public String hibernateDialectClassName() {
        return isSqlite() ? SQLITE_DIALECT_CLASS_NAME : H2_DIALECT_CLASS_NAME;
    }

    private static String inferDriverClassName(String jdbcUrl) {
        if (jdbcUrl.startsWith("jdbc:h2:")) {
            return H2_DRIVER_CLASS_NAME;
        }
        if (jdbcUrl.startsWith("jdbc:sqlite:")) {
            return SQLITE_DRIVER_CLASS_NAME;
        }
        throw new IllegalArgumentException("Cannot infer JDBC driver class from URL: " + jdbcUrl);
    }
}
