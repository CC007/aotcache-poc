package com.example.aotcache.client;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;

import java.net.http.HttpHeaders;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable generic HTTP response envelope returned by {@link StoreApiClient}.
 *
 * <p>Carries HTTP status code, parsed {@link Optional} success body {@code T} (on 2xx responses),
 * parsed {@link Optional} {@link ApiErrorResponse} (on 4xx/5xx error responses such as 400/404/409/422),
 * parsed {@link Optional} {@link ExecutionBranch} from {@link ApiHeaders#EXECUTION_BRANCH},
 * response {@link HttpHeaders}, raw response body text, and round-trip {@code durationNanos}.
 *
 * @param <T> expected deserialized success body type
 */
public record ApiCallResult<T>(
        int statusCode,
        Optional<T> body,
        Optional<ApiErrorResponse> errorBody,
        Optional<ExecutionBranch> executionBranch,
        HttpHeaders headers,
        String rawBody,
        long durationNanos
) {

    public ApiCallResult {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(errorBody, "errorBody");
        Objects.requireNonNull(executionBranch, "executionBranch");
        Objects.requireNonNull(headers, "headers");
        rawBody = rawBody == null ? "" : rawBody;
        if (durationNanos <= 0L) {
            throw new IllegalArgumentException("durationNanos must be strictly positive, got: " + durationNanos);
        }
    }

    /**
     * Returns {@code true} when {@link #statusCode()} is in {@code [200, 300)}.
     */
    public boolean is2xxSuccessful() {
        return statusCode >= 200 && statusCode < 300;
    }

    /**
     * Returns {@code true} when {@link #statusCode()} is in {@code [400, 500)}.
     */
    public boolean is4xxClientError() {
        return statusCode >= 400 && statusCode < 500;
    }

    /**
     * Returns {@code true} when {@link #statusCode()} is {@code >= 400}.
     */
    public boolean isError() {
        return statusCode >= 400;
    }

    /**
     * Returns the elapsed call duration as a {@link Duration}.
     */
    public Duration duration() {
        return Duration.ofNanos(durationNanos);
    }

    /**
     * Returns the elapsed call duration in fractional milliseconds.
     */
    public double durationMillis() {
        return durationNanos / 1_000_000.0;
    }

    /**
     * Returns the parsed success body or throws {@link IllegalStateException} if absent.
     */
    public T requireBody() {
        return body.orElseThrow(() -> new IllegalStateException(
                "Expected success response body for HTTP " + statusCode + ", rawBody=" + rawBody));
    }

    /**
     * Returns the parsed {@link ApiErrorResponse} or throws {@link IllegalStateException} if absent.
     */
    public ApiErrorResponse requireErrorBody() {
        return errorBody.orElseThrow(() -> new IllegalStateException(
                "Expected ApiErrorResponse body for HTTP " + statusCode + ", rawBody=" + rawBody));
    }

    /**
     * Converts this {@link ApiCallResult} to an {@link ApiCallResponse} view.
     */
    public ApiCallResponse<T> toCallResponse() {
        return new ApiCallResponse<>(
                statusCode,
                executionBranch,
                headers,
                rawBody,
                body.orElse(null),
                errorBody.orElse(null),
                durationNanos
        );
    }
}
