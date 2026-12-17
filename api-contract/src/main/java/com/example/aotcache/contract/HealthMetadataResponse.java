package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Database-agnostic readiness and runtime metadata probe payload returned by {@code GET /api/health}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthMetadataResponse(
        @JsonProperty("status") String status,
        @JsonProperty("startupEpochMillis") long startupEpochMillis,
        @JsonProperty("startupNanoTime") long startupNanoTime,
        @JsonProperty("readyEpochMillis") long readyEpochMillis,
        @JsonProperty("javaVersion") String javaVersion,
        @JsonProperty("databaseUrl") String databaseUrl,
        @JsonProperty("databaseDriver") String databaseDriver,
        @JsonProperty("aotCacheActive") boolean aotCacheActive,
        @JsonProperty("jvmAotArguments") List<String> jvmAotArguments
) {
    public HealthMetadataResponse {
        jvmAotArguments = jvmAotArguments == null ? List.of() : List.copyOf(jvmAotArguments);
    }

    public HealthMetadataResponse(
            String status,
            long startupEpochMillis,
            long startupNanoTime,
            long readyEpochMillis,
            String javaVersion,
            boolean aotCacheActive,
            List<String> jvmAotArguments) {
        this(
                status,
                startupEpochMillis,
                startupNanoTime,
                readyEpochMillis,
                javaVersion,
                null,
                null,
                aotCacheActive,
                jvmAotArguments);
    }
}
