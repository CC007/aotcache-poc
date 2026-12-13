package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * Supported persistent file-backed database engines for the store application.
 */
public enum DatabaseEngine {

    H2("h2", "org.h2.Driver", "org.hibernate.dialect.H2Dialect"),
    SQLITE("sqlite", "org.sqlite.JDBC", "org.hibernate.community.dialect.SQLiteDialect");

    private final String propertyValue;
    private final String driverClassName;
    private final String hibernateDialect;

    DatabaseEngine(String propertyValue, String driverClassName, String hibernateDialect) {
        this.propertyValue = propertyValue;
        this.driverClassName = driverClassName;
        this.hibernateDialect = hibernateDialect;
    }

    @JsonValue
    public String propertyValue() {
        return propertyValue;
    }

    public String driverClassName() {
        return driverClassName;
    }

    public String hibernateDialect() {
        return hibernateDialect;
    }

    public String defaultAotCacheFileName() {
        return "store-app-" + propertyValue + ".aot";
    }

    @JsonCreator
    public static DatabaseEngine fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Database engine value must not be null or blank (expected 'h2' or 'sqlite')");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "h2" -> H2;
            case "sqlite" -> SQLITE;
            default -> throw new IllegalArgumentException(
                    "Unsupported database engine '" + raw + "'. Supported values: h2, sqlite");
        };
    }

    public static DatabaseEngine fromPropertyOrDefault(String raw, DatabaseEngine defaultEngine) {
        if (raw == null || raw.isBlank()) {
            return defaultEngine;
        }
        return fromString(raw);
    }
}
