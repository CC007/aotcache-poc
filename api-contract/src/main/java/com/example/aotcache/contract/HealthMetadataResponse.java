package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.jspecify.annotations.Nullable;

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
        @JsonProperty("databaseUrl") @Nullable String databaseUrl,
        @JsonProperty("databaseDriver") @Nullable String databaseDriver,
        @JsonProperty("aotCacheActive") boolean aotCacheActive,
        @JsonProperty("jvmAotArguments") @Nullable List<String> jvmAotArguments
) {
    @SuppressWarnings("Var")
    public HealthMetadataResponse {
        jvmAotArguments = jvmAotArguments == null ? List.of() : List.copyOf(jvmAotArguments);
    }

    @Override
    public List<String> jvmAotArguments() {
        return jvmAotArguments == null ? List.of() : jvmAotArguments;
    }
}
