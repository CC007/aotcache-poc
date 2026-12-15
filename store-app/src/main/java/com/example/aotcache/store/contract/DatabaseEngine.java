package com.example.aotcache.store.contract;

import java.util.Locale;

public enum DatabaseEngine {
    H2("h2"),
    SQLITE("sqlite");

    private final String id;

    DatabaseEngine(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static DatabaseEngine fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return H2;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "h2" -> H2;
            case "sqlite" -> SQLITE;
            default -> throw new IllegalArgumentException(
                    "Unsupported database engine '" + raw + "'. Expected 'h2' or 'sqlite'.");
        };
    }
}
