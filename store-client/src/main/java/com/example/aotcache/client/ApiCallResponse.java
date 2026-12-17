package com.example.aotcache.client;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ExecutionBranch;

import java.net.http.HttpHeaders;
import java.util.Objects;
import java.util.Optional;

/**
 * Captures an HTTP call result together with parsed {@link ExecutionBranch} header (when present)
 * and measured round-trip duration in nanoseconds.
 *
 * @see ApiCallResult
 */
public record ApiCallResponse<T>(
        int statusCode,
        Optional<ExecutionBranch> executionBranch,
        HttpHeaders headers,
        String rawBody,
        T body,
        ApiErrorResponse errorBody,
        long durationNanos
) {
    public ApiCallResponse {
        Objects.requireNonNull(executionBranch, "executionBranch");
        Objects.requireNonNull(headers, "headers");
        rawBody = rawBody == null ? "" : rawBody;
    }

    public boolean is2xxSuccessful() {
        return statusCode >= 200 && statusCode < 300;
    }

    public boolean is4xxClientError() {
        return statusCode >= 400 && statusCode < 500;
    }

    public Optional<T> optionalBody() {
        return Optional.ofNullable(body);
    }

    public Optional<ApiErrorResponse> optionalErrorBody() {
        return Optional.ofNullable(errorBody);
    }

    public ApiCallResult<T> toCallResult() {
        return new ApiCallResult<>(
                statusCode,
                Optional.ofNullable(body),
                Optional.ofNullable(errorBody),
                executionBranch,
                headers,
                rawBody,
                Math.max(1L, durationNanos)
        );
    }
}
