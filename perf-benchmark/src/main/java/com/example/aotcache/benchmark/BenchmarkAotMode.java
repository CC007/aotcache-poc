package com.example.aotcache.benchmark;

import com.example.aotcache.launcher.AotMode;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.List;
import java.util.Locale;

/**
 * Benchmark execution mode corresponding to {@code -PaotCache=false|true|compare}
 * and {@code --aotMode=false|true|compare}.
 */
public enum BenchmarkAotMode {

    FALSE("false", List.of(AotMode.NONE)),
    TRUE("true", List.of(AotMode.USE_CACHE)),
    COMPARE("compare", List.of(AotMode.NONE, AotMode.USE_CACHE));

    private final String cliValue;
    private final List<AotMode> runSequence;

    BenchmarkAotMode(String cliValue, List<AotMode> runSequence) {
        this.cliValue = cliValue;
        this.runSequence = List.copyOf(runSequence);
    }

    @JsonValue
    public String cliValue() {
        return cliValue;
    }

    /**
     * Ordered sequence of cold-start {@link AotMode} runs executed by this benchmark mode.
     */
    public List<AotMode> runSequence() {
        return runSequence;
    }

    public boolean requiresAotCacheFile() {
        return this == TRUE || this == COMPARE;
    }

    public boolean isComparison() {
        return this == COMPARE;
    }

    @JsonCreator
    public static BenchmarkAotMode fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(
                    "Benchmark AOT mode must not be null or blank (expected 'false', 'true', or 'compare')");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "false", "none", "off" -> FALSE;
            case "true", "use_cache", "on" -> TRUE;
            case "compare", "both" -> COMPARE;
            default -> throw new IllegalArgumentException(
                    "Unsupported benchmark AOT mode '" + raw + "'. Expected: false, true, or compare");
        };
    }

    public static BenchmarkAotMode fromStringOrDefault(String raw, BenchmarkAotMode defaultMode) {
        if (raw == null || raw.isBlank()) {
            return defaultMode;
        }
        return fromString(raw);
    }
}
