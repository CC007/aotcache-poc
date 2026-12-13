package com.example.aotcache.launcher;

import java.time.Duration;
import java.util.Objects;

/**
 * High-resolution monotonic Time-Until-First-Response (TTFR) measurement captured from
 * {@code t0 = System.nanoTime()} immediately prior to {@code ProcessBuilder.start()} until
 * {@code tFirst = System.nanoTime()} upon receipt of the first {@code HTTP 200} readiness response.
 */
public record TtfrMeasurement(
        long startNanoTime,
        long firstResponseNanoTime,
        long ttfrNanos,
        int probeAttempts,
        String rawResponseBody,
        HealthMetadataResponse healthMetadata
) {

    public TtfrMeasurement {
        if (ttfrNanos < 0L) {
            throw new IllegalArgumentException("ttfrNanos must be non-negative, got: " + ttfrNanos);
        }
        if (probeAttempts <= 0) {
            throw new IllegalArgumentException("probeAttempts must be >= 1, got: " + probeAttempts);
        }
        rawResponseBody = rawResponseBody == null ? "" : rawResponseBody;
        Objects.requireNonNull(healthMetadata, "healthMetadata must not be null");
    }

    public Duration duration() {
        return Duration.ofNanos(ttfrNanos);
    }

    public double ttfrMicros() {
        return ttfrNanos / 1_000.0;
    }

    public double ttfrMillis() {
        return ttfrNanos / 1_000_000.0;
    }

    /**
     * Deserializes the raw readiness JSON payload into a caller-specified DTO type
     * (for example {@code :api-contract}'s {@code HealthMetadataResponse}).
     */
    public <T> T readPayloadAs(Class<T> targetType) {
        return HealthMetadataResponse.parseBodyAs(rawResponseBody, targetType);
    }
}
