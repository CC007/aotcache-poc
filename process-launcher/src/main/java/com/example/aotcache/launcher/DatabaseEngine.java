package com.example.aotcache.launcher;

import java.util.Locale;
import java.util.Objects;

/**
 * Supported persistent file-backed database engines forwarded via {@code --app.db.engine=h2|sqlite}.
 *
 * <p>Provides case-insensitive parsing and enum-agnostic conversion so callers can supply either
 * this enum, {@code :api-contract}'s {@code DatabaseEngine} enum, or raw property values.
 */
public enum DatabaseEngine {
    H2("h2"),
    SQLITE("sqlite");

    private final String cliValue;

    DatabaseEngine(String cliValue) {
        this.cliValue = cliValue;
    }

    /**
     * Lowercase identifier passed to {@code --app.db.engine=<cliValue>}.
     */
    public String cliValue() {
        return cliValue;
    }

    /**
     * Parses {@code "h2"} or {@code "sqlite"} case-insensitively.
     */
    public static DatabaseEngine fromString(String value) {
        Objects.requireNonNull(value, "Database engine string must not be null");
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "h2" -> H2;
            case "sqlite" -> SQLITE;
            default -> throw new IllegalArgumentException(
                    "Unsupported database engine '" + value + "'; expected 'h2' or 'sqlite'");
        };
    }

    /**
     * Converts any enum (such as {@code com.example.aotcache.contract.DatabaseEngine}) by name.
     */
    public static DatabaseEngine fromEnum(Enum<?> engineEnum) {
        Objects.requireNonNull(engineEnum, "Database engine enum must not be null");
        return fromString(engineEnum.name());
    }
}
