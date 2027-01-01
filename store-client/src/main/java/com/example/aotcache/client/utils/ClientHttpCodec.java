package com.example.aotcache.client.utils;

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
import org.jspecify.annotations.Nullable;

/**
 * Stateless utility enum for pure HTTP request building, JSON payload mapping,
 * {@link ApiHeaders#EXECUTION_BRANCH} extraction, and {@link ApiCallResult} assembly.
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
            @Nullable Map<String, String> headers,
            @Nullable Object requestBody
    ) {
        Objects.requireNonNull(normalizedBaseUri, "normalizedBaseUri");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(pathAndQuery, "pathAndQuery");

        var targetUri = ClientUris.resolvePath(normalizedBaseUri, pathAndQuery);
        var builder = HttpRequest.newBuilder(targetUri)
                .timeout(requestTimeout)
                .header("Accept", "application/json");

        if (headers != null) {
            for (var header : headers.entrySet()) {
                if (header.getKey() != null && header.getValue() != null) {
                    builder.header(header.getKey(), header.getValue());
                }
            }
        }

        if (requestBody == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            var jsonPayload = serializeJson(objectMapper, requestBody);
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8));
        }

        return builder.build();
    }

    /**
     * Builds optional {@link ApiHeaders#IDEMPOTENCY_KEY} header map when {@code idempotencyKey} is non-blank.
     */
    public static Map<String, String> idempotencyHeader(@Nullable String idempotencyKey) {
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

        var positiveDurationNanos = Math.max(1L, durationNanos);
        var branch = extractExecutionBranch(response.headers());
        var rawBody = response.body() == null ? "" : response.body();
        var status = response.statusCode();
        var is2xx = status >= 200 && status < 300;

        var successBody = is2xx ? Optional.of(rawBody) : Optional.<String>empty();
        var errorBody = (status >= 400 && !rawBody.isBlank())
                ? Optional.ofNullable(tryDeserializeError(objectMapper, rawBody))
                : Optional.<ApiErrorResponse>empty();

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

        Optional<T> parsedBody;
        Optional<ApiErrorResponse> errorBody;

        if (!raw.rawBody().isBlank()) {
            if (raw.is2xxSuccessful()) {
                if (responseType == String.class) {
                    parsedBody = Optional.of((T) raw.rawBody());
                } else {
                    parsedBody = Optional.ofNullable(deserializeJson(objectMapper, raw.rawBody(), responseType));
                }
                errorBody = raw.errorBody();
            } else {
                parsedBody = Optional.empty();
                errorBody = raw.errorBody().isEmpty()
                        ? Optional.ofNullable(tryDeserializeError(objectMapper, raw.rawBody()))
                        : raw.errorBody();
            }
        } else if (raw.is2xxSuccessful() && responseType == String.class) {
            parsedBody = Optional.of((T) raw.rawBody());
            errorBody = raw.errorBody();
        } else {
            parsedBody = Optional.empty();
            errorBody = raw.errorBody();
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
    public static @Nullable ApiErrorResponse tryDeserializeError(ObjectMapper objectMapper, @Nullable String json) {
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
