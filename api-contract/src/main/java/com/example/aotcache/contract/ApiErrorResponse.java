package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Map;

/**
 * Standardized error payload returned for 4xx/5xx API responses alongside {@link ApiHeaders#EXECUTION_BRANCH}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(
        @JsonProperty("errorCode") String errorCode,
        @JsonProperty("message") String message,
        @JsonProperty("status") int status,
        @JsonProperty("path") String path,
        @JsonProperty("branch") ExecutionBranch branch,
        @JsonProperty("timestamp") Instant timestamp,
        @JsonProperty("details") Map<String, String> details
) {
    public ApiErrorResponse {
        details = details == null ? Map.of() : Map.copyOf(details);
    }
}
