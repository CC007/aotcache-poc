package com.example.aotcache.dbsetup;

import java.nio.file.Path;

/**
 * Standalone CLI entrypoint for {@link StoreDatabasePreparer}.
 *
 * <p>Accepts {@code --store.db.dir=<path>} (or {@code --store.data.dir=<path>}) along with optional
 * JDBC URL, driver class, username, and password overrides for SQLite or custom JDBC portability.
 */
public enum StoreDatabasePreparerMain {
    ; // no instance

    private static final String STORE_DB_DIR_PREFIX = "--store.db.dir=";
    private static final String STORE_DATA_DIR_PREFIX = "--store.data.dir=";
    private static final String JDBC_URL_PREFIX = "--jdbc.url=";
    private static final String SPRING_DATASOURCE_URL_PREFIX = "--spring.datasource.url=";
    private static final String JDBC_DRIVER_PREFIX = "--jdbc.driver=";
    private static final String SPRING_DATASOURCE_DRIVER_PREFIX = "--spring.datasource.driver-class-name=";
    private static final String JDBC_USERNAME_PREFIX = "--jdbc.username=";
    private static final String SPRING_DATASOURCE_USERNAME_PREFIX = "--spring.datasource.username=";
    private static final String JDBC_PASSWORD_PREFIX = "--jdbc.password=";
    private static final String SPRING_DATASOURCE_PASSWORD_PREFIX = "--spring.datasource.password=";

    public static void main(String[] args) {
        StoreDatabaseConfig config = parseArgs(args);
        StoreDatabasePreparer.prepare(config);
    }

    public static StoreDatabaseConfig parseArgs(String[] args) {
        String dbDirValue = null;
        String jdbcUrl = null;
        String driverClassName = null;
        String username = null;
        String password = null;

        if (args != null) {
            for (String arg : args) {
                if (arg == null || arg.isBlank()) {
                    continue;
                }
                if (arg.startsWith(STORE_DB_DIR_PREFIX)) {
                    dbDirValue = arg.substring(STORE_DB_DIR_PREFIX.length());
                } else if (arg.startsWith(STORE_DATA_DIR_PREFIX)) {
                    dbDirValue = arg.substring(STORE_DATA_DIR_PREFIX.length());
                } else if (arg.startsWith(JDBC_URL_PREFIX)) {
                    jdbcUrl = arg.substring(JDBC_URL_PREFIX.length());
                } else if (arg.startsWith(SPRING_DATASOURCE_URL_PREFIX)) {
                    jdbcUrl = arg.substring(SPRING_DATASOURCE_URL_PREFIX.length());
                } else if (arg.startsWith(JDBC_DRIVER_PREFIX)) {
                    driverClassName = arg.substring(JDBC_DRIVER_PREFIX.length());
                } else if (arg.startsWith(SPRING_DATASOURCE_DRIVER_PREFIX)) {
                    driverClassName = arg.substring(SPRING_DATASOURCE_DRIVER_PREFIX.length());
                } else if (arg.startsWith(JDBC_USERNAME_PREFIX)) {
                    username = arg.substring(JDBC_USERNAME_PREFIX.length());
                } else if (arg.startsWith(SPRING_DATASOURCE_USERNAME_PREFIX)) {
                    username = arg.substring(SPRING_DATASOURCE_USERNAME_PREFIX.length());
                } else if (arg.startsWith(JDBC_PASSWORD_PREFIX)) {
                    password = arg.substring(JDBC_PASSWORD_PREFIX.length());
                } else if (arg.startsWith(SPRING_DATASOURCE_PASSWORD_PREFIX)) {
                    password = arg.substring(SPRING_DATASOURCE_PASSWORD_PREFIX.length());
                }
            }
        }

        if (dbDirValue == null || dbDirValue.isBlank()) {
            dbDirValue = System.getProperty(
                    "store.db.dir",
                    System.getProperty("store.data.dir", StoreDatabaseConfig.DEFAULT_DB_DIR));
        }

        Path dbDir = Path.of(dbDirValue).toAbsolutePath().normalize();
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            StoreDatabaseConfig defaultH2 = StoreDatabaseConfig.forH2Directory(dbDir);
            return new StoreDatabaseConfig(
                    dbDir,
                    defaultH2.jdbcUrl(),
                    driverClassName != null && !driverClassName.isBlank()
                            ? driverClassName
                            : defaultH2.driverClassName(),
                    username != null ? username : defaultH2.username(),
                    password != null ? password : defaultH2.password());
        }

        boolean h2Url = jdbcUrl.trim().startsWith("jdbc:h2:");
        String resolvedUsername = username != null
                ? username
                : (h2Url ? StoreDatabaseConfig.DEFAULT_H2_USERNAME : "");
        String resolvedPassword = password != null
                ? password
                : (h2Url ? StoreDatabaseConfig.DEFAULT_H2_PASSWORD : "");

        return new StoreDatabaseConfig(
                dbDir,
                jdbcUrl,
                driverClassName,
                resolvedUsername,
                resolvedPassword);
    }
}
