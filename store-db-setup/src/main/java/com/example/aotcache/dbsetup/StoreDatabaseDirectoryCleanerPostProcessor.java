package com.example.aotcache.dbsetup;

import com.zaxxer.hikari.HikariConfig;
import java.nio.file.Path;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

/**
 * Cleans the target {@code store.db.dir} immediately before HikariCP initializes the file-backed
 * database and enables foreign-key enforcement when running against SQLite.
 */
@Component
class StoreDatabaseDirectoryCleanerPostProcessor implements BeanPostProcessor {

    private final String dbDir;
    private final String jdbcUrl;
    private boolean cleaned;

    StoreDatabaseDirectoryCleanerPostProcessor(
            @Value("${store.db.dir}") String dbDir,
            @Value("${spring.datasource.url}") String jdbcUrl) {
        this.dbDir = dbDir;
        this.jdbcUrl = jdbcUrl;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
        if (!cleaned && bean instanceof HikariConfig) {
            cleaned = true;
            StoreDatabasePreparerMain.cleanDatabaseDirectory(Path.of(dbDir));
        }
        if (bean instanceof HikariConfig hikariConfig && jdbcUrl.startsWith("jdbc:sqlite:")) {
            var initSql = hikariConfig.getConnectionInitSql();
            if (initSql == null || initSql.isBlank()) {
                hikariConfig.setConnectionInitSql("PRAGMA foreign_keys = ON");
            }
        }
        return bean;
    }
}
