package com.example.aotcache.client.utils;

import com.example.aotcache.client.ApiCallResponse;
import com.example.aotcache.client.ApiCallResult;
import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Stateless utility enum for pure HTTP request building, JSON payload mapping,
 * {@link ApiHeaders#EXECUTION_BRANCH} extraction, and {@link ApiCallResult} / {@link ApiCallResponse} assembly.
 */
public enum ClientHttpCodec {
    ; // no instance

    /**
     * Builds an immutable {@link HttpRequest} with {@code Accept: application/json},
     * custom headers, and optional JSON-serialized request body.
     */
    public static HttpRequest buildRequest(
            URI normalizedBaseUri,
            Duration requestTimeout,
            ObjectMapper objectMapper,
            String method,
            String pathAndQuery,
            Map<String, String> headers,
            Object requestBody
    ) {
        Objects.requireNonNull(normalizedBaseUri, "normalizedBaseUri");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(pathAndQuery, "pathAndQuery");

        URI targetUri = ClientUris.resolvePath(normalizedBaseUri, pathAndQuery);
        HttpRequest.Builder builder = HttpRequest.newBuilder(targetUri)
                .timeout(requestTimeout)
                .header("Accept", "application/json");

        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                if (header.getKey() != null && header.getValue() != null) {
                    builder.header(header.getKey(), header.getValue());
                }
            }
        }

        if (requestBody == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            String jsonPayload = serializeJson(objectMapper, requestBody);
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8));
        }

        return builder.build();
    }

    /**
     * Builds optional {@link ApiHeaders#IDEMPOTENCY_KEY} header map when {@code idempotencyKey} is non-blank.
     */
    public static Map<String, String> idempotencyHeader(String idempotencyKey) {
        return (idempotencyKey == null || idempotencyKey.isBlank())
                ? Map.of()
                : Map.of(ApiHeaders.IDEMPOTENCY_KEY, idempotencyKey);
    }

    /**
     * Extracts {@link ExecutionBranch} from the {@link ApiHeaders#EXECUTION_BRANCH} response header when present.
     */
    public static Optional<ExecutionBranch> extractExecutionBranch(HttpHeaders headers) {
        Objects.requireNonNull(headers, "headers");
        return headers.firstValue(ApiHeaders.EXECUTION_BRANCH)
                .filter(value -> !value.isBlank())
                .map(value -> ExecutionBranch.findByHeaderValue(value)
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Unknown execution branch header value: '" + value + "'"
                        )));
    }

    /**
     * Maps a raw JDK {@link HttpResponse} and elapsed nanoseconds into a raw {@link ApiCallResult}.
     */
    public static ApiCallResult<String> toRawCallResult(
            ObjectMapper objectMapper,
            HttpResponse<String> response,
            long durationNanos
    ) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(response, "response");

        long positiveDurationNanos = Math.max(1L, durationNanos);
        Optional<ExecutionBranch> branch = extractExecutionBranch(response.headers());
        String rawBody = response.body() == null ? "" : response.body();
        int status = response.statusCode();
        boolean is2xx = status >= 200 && status < 300;

        Optional<String> successBody = is2xx ? Optional.of(rawBody) : Optional.empty();
        Optional<ApiErrorResponse> errorBody = (status >= 400 && !rawBody.isBlank())
                ? Optional.ofNullable(tryDeserializeError(objectMapper, rawBody))
                : Optional.empty();

        return new ApiCallResult<>(
                status,
                successBody,
                errorBody,
                branch,
                response.headers(),
                rawBody,
                positiveDurationNanos
        );
    }

    /**
     * Converts a raw {@link ApiCallResult} into a typed {@link ApiCallResult}, deserializing
     * {@code responseType} on 2xx responses or {@link ApiErrorResponse} on non-2xx responses.
     */
    @SuppressWarnings("unchecked")
    public static <T> ApiCallResult<T> toTypedCallResult(
            ObjectMapper objectMapper,
            ApiCallResult<String> raw,
            Class<T> responseType
    ) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(raw, "raw");
        Objects.requireNonNull(responseType, "responseType");

        Optional<T> parsedBody = Optional.empty();
        Optional<ApiErrorResponse> errorBody = raw.errorBody();

        if (!raw.rawBody().isBlank()) {
            if (raw.is2xxSuccessful()) {
                if (responseType == String.class) {
                    parsedBody = Optional.of((T) raw.rawBody());
                } else {
                    parsedBody = Optional.ofNullable(deserializeJson(objectMapper, raw.rawBody(), responseType));
                }
            } else if (errorBody.isEmpty()) {
                errorBody = Optional.ofNullable(tryDeserializeError(objectMapper, raw.rawBody()));
            }
        } else if (raw.is2xxSuccessful() && responseType == String.class) {
            parsedBody = Optional.of((T) raw.rawBody());
        }

        return new ApiCallResult<>(
                raw.statusCode(),
                parsedBody,
                errorBody,
                raw.executionBranch(),
                raw.headers(),
                raw.rawBody(),
                raw.durationNanos()
        );
    }

    /**
     * Maps a raw JDK {@link HttpResponse} and elapsed nanoseconds into a raw {@link ApiCallResponse}.
     */
    public static ApiCallResponse<String> toRawCallResponse(
            ObjectMapper objectMapper,
            HttpResponse<String> response,
            long durationNanos
    ) {
        ApiCallResult<String> result = toRawCallResult(objectMapper, response, durationNanos);
        return new ApiCallResponse<>(
                result.statusCode(),
                result.executionBranch(),
                result.headers(),
                result.rawBody(),
                result.rawBody(),
                result.errorBody().orElse(null),
                result.durationNanos()
        );
    }

    /**
     * Converts a raw {@link ApiCallResponse} into a typed {@link ApiCallResponse}, deserializing
     * {@code responseType} on 2xx responses or {@link ApiErrorResponse} on non-2xx responses.
     */
    public static <T> ApiCallResponse<T> toTypedCallResponse(
            ObjectMapper objectMapper,
            ApiCallResponse<String> raw,
            Class<T> responseType
    ) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(raw, "raw");
        Objects.requireNonNull(responseType, "responseType");

        T parsedBody = null;
        ApiErrorResponse errorBody = raw.errorBody();

        if (!raw.rawBody().isBlank()) {
            if (raw.is2xxSuccessful()) {
                parsedBody = deserializeJson(objectMapper, raw.rawBody(), responseType);
            } else if (errorBody == null) {
                errorBody = tryDeserializeError(objectMapper, raw.rawBody());
            }
        }

        return new ApiCallResponse<>(
                raw.statusCode(),
                raw.executionBranch(),
                raw.headers(),
                raw.rawBody(),
                parsedBody,
                errorBody,
                Math.max(1L, raw.durationNanos())
        );
    }

    /**
     * Serializes a request payload to JSON (returning raw strings unchanged).
     */
    public static String serializeJson(ObjectMapper objectMapper, Object value) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(value, "value");
        if (value instanceof String rawJson) {
            return rawJson;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException(
                    "Failed to serialize request payload of type " + value.getClass().getName(), ex);
        }
    }

    /**
     * Deserializes a JSON string into {@code targetType}.
     */
    public static <T> T deserializeJson(ObjectMapper objectMapper, String json, Class<T> targetType) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(targetType, "targetType");
        try {
            return objectMapper.readValue(json, targetType);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(
                    "Failed to deserialize JSON into " + targetType.getSimpleName() + ": " + json, ex);
        }
    }

    /**
     * Best-effort deserialization of a structured {@link ApiErrorResponse}, returning {@code null}
     * if the response body is not a structured error JSON object.
     */
    public static ApiErrorResponse tryDeserializeError(ObjectMapper objectMapper, String json) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, ApiErrorResponse.class);
        } catch (JsonProcessingException ignored) {
            return null;
        }
    }
}
