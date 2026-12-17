package com.example.aotcache.client;

import com.example.aotcache.client.scenario.template.BranchScenarioTemplate;
import com.example.aotcache.client.utils.ClientHttpCodec;
import com.example.aotcache.client.utils.ClientUris;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Shared JDK {@link HttpClient}-backed client built on {@code :api-contract} for invoking
 * {@code :store-app} endpoints from {@code :integration-tests} and {@code :perf-benchmark}.
 *
 * <p>Delegates pure URI construction/normalization to {@link ClientUris} and pure request/response
 * JSON mapping &amp; header extraction to {@link ClientHttpCodec}, keeping this class focused on
 * endpoint orchestration and transport execution.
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
        this.baseUri = ClientUris.normalizeBaseUri(baseUri);
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        if (requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("requestTimeout must be positive");
        }
    }

    public static StoreApiClient forPort(int port) {
        return new StoreApiClient(ClientUris.localhostUri(port));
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
        return sendTyped(buildRequest("GET", ApiHeaders.HEALTH_PATH, Map.of(), null), HealthMetadataResponse.class);
    }

    /**
     * Sends {@code POST /actuator/shutdown} to request graceful Spring Boot shutdown.
     */
    public ApiCallResponse<String> triggerActuatorShutdown() {
        return sendRaw(buildRequest("POST", "/actuator/shutdown", Map.of(), Map.of()));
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
        String path = ClientUris.catalogProductsPath(featuredOnly, category, minPrice, maxPrice, sort, page, size);
        return sendTyped(buildRequest("GET", path, Map.of(), null), CatalogPageResponse.class);
    }

    /**
     * Calls {@code GET /api/products/{sku}}.
     */
    public ApiCallResponse<ProductDetailResponse> getProductDetail(String sku) {
        String path = ClientUris.productDetailPath(sku);
        return sendTyped(buildRequest("GET", path, Map.of(), null), ProductDetailResponse.class);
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
        String path = ClientUris.inventoryStatusPath(sku);
        return sendTyped(buildRequest("GET", path, Map.of(), null), InventoryStatusResponse.class);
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
        Map<String, String> headers = ClientHttpCodec.idempotencyHeader(idempotencyKey);
        HttpRequest request = buildRequest("POST", ApiHeaders.ORDERS_PATH, headers, orderRequest);
        return sendTyped(request, OrderResponse.class);
    }

    /**
     * Calls {@code GET /api/orders/{orderId}}.
     */
    public ApiCallResponse<OrderResponse> getOrder(String orderId) {
        String path = ClientUris.orderDetailPath(orderId);
        return sendTyped(buildRequest("GET", path, Map.of(), null), OrderResponse.class);
    }

    public HttpRequest buildRequest(
            String method,
            String pathAndQuery,
            Map<String, String> headers,
            Object requestBody
    ) {
        return ClientHttpCodec.buildRequest(
                baseUri,
                requestTimeout,
                objectMapper,
                method,
                pathAndQuery,
                headers,
                requestBody
        );
    }

    public <T> ApiCallResponse<T> sendTyped(HttpRequest request, Class<T> responseType) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(responseType, "responseType");
        ApiCallResponse<String> raw = sendRaw(request);
        return ClientHttpCodec.toTypedCallResponse(objectMapper, raw, responseType);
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
            return ClientHttpCodec.toRawCallResponse(objectMapper, response, durationNanos);
        } catch (IOException ex) {
            throw new UncheckedIOException("HTTP request failed for " + request.method() + " " + request.uri(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during HTTP request to " + request.uri(), ex);
        }
    }
}
