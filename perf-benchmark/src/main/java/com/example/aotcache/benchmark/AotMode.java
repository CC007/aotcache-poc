package com.example.aotcache.benchmark;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Execution mode for cold-start {@code AOTCache} benchmarking controlled via {@code -PaotCache} / {@code -Daot.cache.mode}.
 */
public enum AotMode {

    FALSE("false", true, false),
    TRUE("true", false, true),
    COMPARE("compare", true, true);

    private final String propertyValue;
    private final boolean runsBaseline;
    private final boolean runsAotCache;

    AotMode(String propertyValue, boolean runsBaseline, boolean runsAotCache) {
        this.propertyValue = propertyValue;
        this.runsBaseline = runsBaseline;
        this.runsAotCache = runsAotCache;
    }

    @JsonValue
    public String propertyValue() {
        return propertyValue;
    }

    public boolean runsBaseline() {
        return runsBaseline;
    }

    public boolean runsAotCache() {
        return runsAotCache;
    }

    @JsonCreator
    public static AotMode parse(@Nullable String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new IllegalArgumentException(
                    "AotMode value must not be null or blank (expected 'false', 'true', or 'compare')");
        }
        var normalized = rawValue.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "false" -> FALSE;
            case "true" -> TRUE;
            case "compare" -> COMPARE;
            default -> throw new IllegalArgumentException(
                    "Unsupported aot.cache.mode '" + rawValue + "' (expected 'false', 'true', or 'compare')");
        };
    }
}
