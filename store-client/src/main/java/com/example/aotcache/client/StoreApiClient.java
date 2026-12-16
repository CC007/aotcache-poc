package com.example.aotcache.client;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Shared JDK {@link HttpClient}-backed client built on {@code :api-contract} for invoking
 * {@code :store-app} endpoints from {@code :integration-tests} and {@code :perf-benchmark}.
 *
 * <p>Provides typed API calls, lightweight {@code GET /api/health} readiness probing, and direct
 * execution of {@link BranchScenarioTemplate} requests while capturing {@link ApiHeaders#EXECUTION_BRANCH},
 * status codes, response payloads, and round-trip latency in nanoseconds.
 */
public final class StoreApiClient {

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    public static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(15);

    private final URI baseUri;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Duration requestTimeout;

    public StoreApiClient(URI baseUri) {
        this(
                baseUri,
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(DEFAULT_CONNECT_TIMEOUT)
                        .build(),
                ContractJson.mapper(),
                DEFAULT_REQUEST_TIMEOUT
        );
    }

    public StoreApiClient(URI baseUri, HttpClient httpClient, ObjectMapper objectMapper, Duration requestTimeout) {
        Objects.requireNonNull(baseUri, "baseUri");
        if (baseUri.getScheme() == null || baseUri.getHost() == null) {
            throw new IllegalArgumentException("baseUri must specify scheme and host: " + baseUri);
        }
        this.baseUri = normalizeBaseUri(baseUri);
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        if (requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("requestTimeout must be positive");
        }
    }

    public static StoreApiClient forPort(int port) {
        if (port <= 0 || port > 65_535) {
            throw new IllegalArgumentException("port must be in 1..65535, got: " + port);
        }
        return new StoreApiClient(URI.create("http://127.0.0.1:" + port));
    }

    public URI baseUri() {
        return baseUri;
    }

    public HttpClient httpClient() {
        return httpClient;
    }

    public ObjectMapper objectMapper() {
        return objectMapper;
    }

    /**
     * Captures an HTTP call result together with parsed {@link ExecutionBranch} header (when present)
     * and measured round-trip duration in nanoseconds.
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
    }

    /**
     * Executes a {@link BranchScenarioTemplate} request and returns raw + branch metadata.
     */
    public ApiCallResponse<String> executeScenario(BranchScenarioTemplate template) {
        Objects.requireNonNull(template, "template");
        HttpRequest request = buildRequest(
                template.httpMethod(),
                template.requestPath(),
                template.headers(),
                template.requestBody()
        );
        return sendRaw(request);
    }

    /**
     * Calls {@code GET /api/health} and parses {@link HealthMetadataResponse} on 2xx.
     */
    public ApiCallResponse<HealthMetadataResponse> getHealth() {
        HttpRequest request = buildRequest("GET", ApiHeaders.HEALTH_PATH, Map.of(), null);
        return sendTyped(request, HealthMetadataResponse.class);
    }

    /**
     * Sends {@code POST /actuator/shutdown} to request graceful Spring Boot shutdown.
     */
    public ApiCallResponse<String> triggerActuatorShutdown() {
        HttpRequest request = buildRequest("POST", "/actuator/shutdown", Map.of(), Map.of());
        return sendRaw(request);
    }

    /**
     * Calls {@code GET /api/products} with optional filtering and sorting parameters.
     */
    public ApiCallResponse<CatalogPageResponse> listProducts(
            Boolean featuredOnly,
            String category,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            ProductSort sort,
            Integer page,
            Integer size
    ) {
        List<String> queryParams = new ArrayList<>();
        if (featuredOnly != null) {
            queryParams.add("featuredOnly=" + featuredOnly);
        }
        if (category != null && !category.isBlank()) {
            queryParams.add("category=" + encodeParam(category));
        }
        if (minPrice != null) {
            queryParams.add("minPrice=" + encodeParam(minPrice.toPlainString()));
        }
        if (maxPrice != null) {
            queryParams.add("maxPrice=" + encodeParam(maxPrice.toPlainString()));
        }
        if (sort != null) {
            queryParams.add("sort=" + encodeParam(sort.name()));
        }
        if (page != null) {
            queryParams.add("page=" + page);
        }
        if (size != null) {
            queryParams.add("size=" + size);
        }
        String path = queryParams.isEmpty()
                ? ApiHeaders.PRODUCTS_PATH
                : ApiHeaders.PRODUCTS_PATH + "?" + String.join("&", queryParams);
        HttpRequest request = buildRequest("GET", path, Map.of(), null);
        return sendTyped(request, CatalogPageResponse.class);
    }

    /**
     * Calls {@code GET /api/products/{sku}}.
     */
    public ApiCallResponse<ProductDetailResponse> getProductDetail(String sku) {
        Objects.requireNonNull(sku, "sku");
        String path = ApiHeaders.PRODUCTS_PATH + "/" + encodePathSegment(sku);
        HttpRequest request = buildRequest("GET", path, Map.of(), null);
        return sendTyped(request, ProductDetailResponse.class);
    }

    /**
     * Calls {@code POST /api/pricing/quote}.
     */
    public ApiCallResponse<PriceQuoteResponse> priceQuote(PriceQuoteRequest quoteRequest) {
        Objects.requireNonNull(quoteRequest, "quoteRequest");
        HttpRequest request = buildRequest("POST", ApiHeaders.PRICING_QUOTE_PATH, Map.of(), quoteRequest);
        return sendTyped(request, PriceQuoteResponse.class);
    }

    /**
     * Calls {@code GET /api/inventory/{sku}}.
     */
    public ApiCallResponse<InventoryStatusResponse> getInventoryStatus(String sku) {
        Objects.requireNonNull(sku, "sku");
        String path = "/api/inventory/" + encodePathSegment(sku);
        HttpRequest request = buildRequest("GET", path, Map.of(), null);
        return sendTyped(request, InventoryStatusResponse.class);
    }

    /**
     * Calls {@code POST /api/inventory/reserve}.
     */
    public ApiCallResponse<InventoryReserveResponse> reserveInventory(InventoryReserveRequest reserveRequest) {
        Objects.requireNonNull(reserveRequest, "reserveRequest");
        HttpRequest request = buildRequest("POST", ApiHeaders.INVENTORY_RESERVE_PATH, Map.of(), reserveRequest);
        return sendTyped(request, InventoryReserveResponse.class);
    }

    /**
     * Calls {@code POST /api/orders} with an optional {@code Idempotency-Key} header.
     */
    public ApiCallResponse<OrderResponse> createOrder(CreateOrderRequest orderRequest, String idempotencyKey) {
        Objects.requireNonNull(orderRequest, "orderRequest");
        Map<String, String> headers = (idempotencyKey == null || idempotencyKey.isBlank())
                ? Map.of()
                : Map.of(ApiHeaders.IDEMPOTENCY_KEY, idempotencyKey);
        HttpRequest request = buildRequest("POST", ApiHeaders.ORDERS_PATH, headers, orderRequest);
        return sendTyped(request, OrderResponse.class);
    }

    /**
     * Calls {@code GET /api/orders/{orderId}}.
     */
    public ApiCallResponse<OrderResponse> getOrder(String orderId) {
        Objects.requireNonNull(orderId, "orderId");
        String path = ApiHeaders.ORDERS_PATH + "/" + encodePathSegment(orderId);
        HttpRequest request = buildRequest("GET", path, Map.of(), null);
        return sendTyped(request, OrderResponse.class);
    }

    public HttpRequest buildRequest(
            String method,
            String pathAndQuery,
            Map<String, String> headers,
            Object requestBody
    ) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(pathAndQuery, "pathAndQuery");
        String normalizedPath = pathAndQuery.startsWith("/") ? pathAndQuery : "/" + pathAndQuery;
        URI targetUri = URI.create(baseUri.toString() + normalizedPath);

        HttpRequest.Builder builder = HttpRequest.newBuilder(targetUri)
                .timeout(requestTimeout)
                .header("Accept", "application/json");

        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                builder.header(header.getKey(), header.getValue());
            }
        }

        if (requestBody == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            String jsonPayload = serializeJson(requestBody);
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8));
        }

        return builder.build();
    }

    public <T> ApiCallResponse<T> sendTyped(HttpRequest request, Class<T> responseType) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(responseType, "responseType");
        ApiCallResponse<String> raw = sendRaw(request);
        T parsedBody = null;
        ApiErrorResponse errorBody = raw.errorBody();

        if (!raw.rawBody().isBlank()) {
            if (raw.is2xxSuccessful()) {
                parsedBody = deserializeJson(raw.rawBody(), responseType);
            } else if (errorBody == null) {
                errorBody = tryDeserializeError(raw.rawBody());
            }
        }

        return new ApiCallResponse<>(
                raw.statusCode(),
                raw.executionBranch(),
                raw.headers(),
                raw.rawBody(),
                parsedBody,
                errorBody,
                raw.durationNanos()
        );
    }

    public ApiCallResponse<String> sendRaw(HttpRequest request) {
        Objects.requireNonNull(request, "request");
        long startNanos = System.nanoTime();
        try {
            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            long durationNanos = System.nanoTime() - startNanos;
            Optional<ExecutionBranch> branch = response.headers()
                    .firstValue(ApiHeaders.EXECUTION_BRANCH)
                    .filter(value -> !value.isBlank())
                    .map(ExecutionBranch::fromHeaderValue);

            String rawBody = response.body() == null ? "" : response.body();
            ApiErrorResponse errorBody = (response.statusCode() >= 400 && !rawBody.isBlank())
                    ? tryDeserializeError(rawBody)
                    : null;

            return new ApiCallResponse<>(
                    response.statusCode(),
                    branch,
                    response.headers(),
                    rawBody,
                    rawBody,
                    errorBody,
                    durationNanos
            );
        } catch (IOException ex) {
            throw new UncheckedIOException("HTTP request failed for " + request.method() + " " + request.uri(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during HTTP request to " + request.uri(), ex);
        }
    }

    private String serializeJson(Object value) {
        if (value instanceof String rawJson) {
            return rawJson;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Failed to serialize request payload of type " + value.getClass().getName(), ex);
        }
    }

    private <T> T deserializeJson(String json, Class<T> targetType) {
        try {
            return objectMapper.readValue(json, targetType);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize JSON into " + targetType.getSimpleName() + ": " + json, ex);
        }
    }

    private ApiErrorResponse tryDeserializeError(String json) {
        try {
            return objectMapper.readValue(json, ApiErrorResponse.class);
        } catch (JsonProcessingException ignored) {
            return null;
        }
    }

    private static URI normalizeBaseUri(URI uri) {
        String raw = uri.toString();
        while (raw.endsWith("/")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        return URI.create(raw);
    }

    private static String encodeParam(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String encodePathSegment(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
