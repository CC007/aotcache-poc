package com.example.aotcache.launcher;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.util.List;
import java.util.Objects;

/**
 * Parsed payload from the standalone server's readiness endpoint ({@code GET /api/health}).
 *
 * <p>Tolerates flexible field aliases across DTO evolutions and retains the raw JSON response so
 * callers in {@code :integration-tests} or {@code :perf-benchmark} can also deserialize directly
 * into {@code :api-contract}'s {@code HealthMetadataResponse} via {@link #parseBodyAs(String, Class)}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HealthMetadataResponse(
        @JsonAlias({"status", "state"})
        String status,
        @JsonAlias({"startupEpochMillis", "startedAtEpochMillis", "startupEpochMs", "startupTimestampMillis"})
        Long startupEpochMillis,
        @JsonAlias({"startupNanos", "startupNanoTime", "startedAtNanos", "jvmStartupNanos"})
        Long startupNanos,
        @JsonAlias({"dbEngine", "databaseEngine", "engine"})
        String dbEngine,
        @JsonAlias({"dbFilePath", "databaseFilePath", "dbPath", "dbDir"})
        String dbFilePath,
        @JsonAlias({"jvmAotFlags", "jvmAotArguments", "aotFlags", "activeAotFlags", "jvmFlags"})
        List<String> jvmAotFlags
) {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public HealthMetadataResponse {
        jvmAotFlags = jvmAotFlags == null ? List.of() : List.copyOf(jvmAotFlags);
    }

    /**
     * Parses a JSON health payload into {@link HealthMetadataResponse}, falling back to a default
     * {@code "UP"} record if the endpoint returned an empty or plain-text {@code 200 OK} body.
     */
    public static HealthMetadataResponse fromJsonOrFallback(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            return new HealthMetadataResponse("UP", null, null, null, null, List.of());
        }
        String trimmed = rawBody.trim();
        if (!trimmed.startsWith("{")) {
            return new HealthMetadataResponse(trimmed, null, null, null, null, List.of());
        }
        try {
            HealthMetadataResponse parsed = MAPPER.readValue(trimmed, HealthMetadataResponse.class);
            if (parsed.status() == null || parsed.status().isBlank()) {
                return new HealthMetadataResponse(
                        "UP",
                        parsed.startupEpochMillis(),
                        parsed.startupNanos(),
                        parsed.dbEngine(),
                        parsed.dbFilePath(),
                        parsed.jvmAotFlags()
                );
            }
            return parsed;
        } catch (JsonProcessingException e) {
            throw new ProcessLaunchException("Failed to parse HealthMetadataResponse JSON: " + rawBody, e);
        }
    }

    /**
     * Deserializes a raw JSON response body into an arbitrary target DTO class (e.g., from {@code :api-contract}).
     */
    public static <T> T parseBodyAs(String rawBody, Class<T> targetType) {
        Objects.requireNonNull(rawBody, "rawBody must not be null");
        Objects.requireNonNull(targetType, "targetType must not be null");
        try {
            return MAPPER.readValue(rawBody, targetType);
        } catch (JsonProcessingException e) {
            throw new ProcessLaunchException(
                    "Failed to deserialize health response into " + targetType.getName() + ": " + rawBody, e);
        }
    }
}
