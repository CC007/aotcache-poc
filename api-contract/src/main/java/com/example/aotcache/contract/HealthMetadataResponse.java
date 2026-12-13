package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Readiness and runtime metadata probe payload returned by {@code GET /api/health}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthMetadataResponse(
        @JsonProperty("status") String status,
        @JsonProperty("startupEpochMillis") long startupEpochMillis,
        @JsonProperty("startupNanoTime") long startupNanoTime,
        @JsonProperty("readyEpochMillis") long readyEpochMillis,
        @JsonProperty("databaseEngine") DatabaseEngine databaseEngine,
        @JsonProperty("databaseFilePath") String databaseFilePath,
        @JsonProperty("javaVersion") String javaVersion,
        @JsonProperty("aotCacheActive") boolean aotCacheActive,
        @JsonProperty("jvmAotArguments") List<String> jvmAotArguments
) {
    public HealthMetadataResponse {
        jvmAotArguments = jvmAotArguments == null ? List.of() : List.copyOf(jvmAotArguments);
    }
}
