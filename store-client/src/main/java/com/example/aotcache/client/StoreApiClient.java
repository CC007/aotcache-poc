package com.example.aotcache.client;

import com.example.aotcache.client.scenario.template.BranchScenarioTemplate;
import com.example.aotcache.client.scenario.template.CatalogFastHotListScenario;
import com.example.aotcache.client.scenario.template.CatalogFilteredSortedScenario;
import com.example.aotcache.client.scenario.template.CatalogScenarioTemplate;
import com.example.aotcache.client.scenario.template.InventoryInStockScenario;
import com.example.aotcache.client.scenario.template.InventoryLowStockAlertScenario;
import com.example.aotcache.client.scenario.template.InventoryScenarioTemplate;
import com.example.aotcache.client.scenario.template.OrderScenarioTemplate;
import com.example.aotcache.client.scenario.template.PricingQuoteScenarioTemplate;
import com.example.aotcache.client.scenario.template.ProductDetailActiveScenario;
import com.example.aotcache.client.scenario.template.ProductDetailDiscontinuedScenario;
import com.example.aotcache.client.scenario.template.ProductNotFoundScenario;
import com.example.aotcache.client.scenario.template.ReserveFullScenario;
import com.example.aotcache.client.scenario.template.ReserveOutOfStockScenario;
import com.example.aotcache.client.scenario.template.ReservePartialAllowedScenario;
import com.example.aotcache.client.utils.ClientHttpCodec;
import com.example.aotcache.client.utils.ClientUris;
import com.example.aotcache.contract.ApiPaths;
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
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;

/**
 * Shared JDK 27 {@link HttpClient}-backed client built on {@code :api-contract} for invoking
 * {@code :store-app} REST endpoints, readiness probes, graceful Actuator shutdown, and
 * {@link BranchScenarioTemplate} scenarios from {@code :integration-tests} and {@code :perf-benchmark}.
 *
 * <p>Implements {@link AutoCloseable} so owned {@link HttpClient} selector/connection resources are
 * deterministically released, and exposes configurable connect and per-request timeouts via
 * {@link #builder(URI)} for fast cold-start TTFR polling as well as normal steady-state workloads.
 */
public final class StoreApiClient implements AutoCloseable {

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    public static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(15);

    private final URI baseUri;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Duration connectTimeout;
    private final Duration requestTimeout;
    private final boolean closeHttpClientOnClose;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public StoreApiClient(URI baseUri) {
        this(baseUri, DEFAULT_CONNECT_TIMEOUT, DEFAULT_REQUEST_TIMEOUT);
    }

    public StoreApiClient(URI baseUri, Duration connectTimeout, Duration requestTimeout) {
        this(
                ClientUris.normalizeBaseUri(baseUri),
                buildDefaultHttpClient(requirePositiveDuration(connectTimeout, "connectTimeout")),
                ContractJson.mapper(),
                connectTimeout,
                requirePositiveDuration(requestTimeout, "requestTimeout"),
                true
        );
    }

    public StoreApiClient(URI baseUri, HttpClient httpClient, ObjectMapper objectMapper, Duration requestTimeout) {
        this(
                ClientUris.normalizeBaseUri(baseUri),
                Objects.requireNonNull(httpClient, "httpClient"),
                Objects.requireNonNull(objectMapper, "objectMapper"),
                httpClient.connectTimeout().orElse(DEFAULT_CONNECT_TIMEOUT),
                requirePositiveDuration(requestTimeout, "requestTimeout"),
                false
        );
    }

    private StoreApiClient(
            URI normalizedBaseUri,
            HttpClient httpClient,
            ObjectMapper objectMapper,
            Duration connectTimeout,
            Duration requestTimeout,
            boolean closeHttpClientOnClose
    ) {
        this.baseUri = Objects.requireNonNull(normalizedBaseUri, "baseUri");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.connectTimeout = requirePositiveDuration(connectTimeout, "connectTimeout");
        this.requestTimeout = requirePositiveDuration(requestTimeout, "requestTimeout");
        this.closeHttpClientOnClose = closeHttpClientOnClose;
    }

    public static StoreApiClient forPort(int port) {
        return new StoreApiClient(ClientUris.localhostUri(port));
    }

    public static StoreApiClient forPort(int port, Duration connectTimeout, Duration requestTimeout) {
        return new StoreApiClient(ClientUris.localhostUri(port), connectTimeout, requestTimeout);
    }

    public static Builder builder(URI baseUri) {
        return new Builder(baseUri);
    }

    public static Builder builderForPort(int port) {
        return new Builder(ClientUris.localhostUri(port));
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

    public Duration connectTimeout() {
        return connectTimeout;
    }

    public Duration requestTimeout() {
        return requestTimeout;
    }

    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true) && closeHttpClientOnClose) {
            httpClient.close();
        }
    }

    // -------------------------------------------------------------------------
    // Typed ApiCallResult<T> Endpoint Methods
    // -------------------------------------------------------------------------

    /**
     * Calls {@code GET /api/products} without filter/sort parameters (hits {@code CATALOG_FAST_HOT_LIST}).
     */
    public ApiCallResult<CatalogPageResponse> getProducts() {
        var request = buildRequest("GET", ApiPaths.PRODUCTS, Map.of(), null);
        return sendForResult(request, CatalogPageResponse.class);
    }

    /**
     * Calls {@code GET /api/products} with optional filter, sort, and pagination parameters.
     */
    public ApiCallResult<CatalogPageResponse> getProducts(
            @Nullable Boolean featuredOnly,
            @Nullable String category,
            @Nullable BigDecimal minPrice,
            @Nullable BigDecimal maxPrice,
            @Nullable ProductSort sort,
            @Nullable Integer page,
            @Nullable Integer size
    ) {
        var path = ClientUris.catalogProductsPath(featuredOnly, category, minPrice, maxPrice, sort, page, size);
        return sendForResult(buildRequest("GET", path, Map.of(), null), CatalogPageResponse.class);
    }

    /**
     * Calls {@code GET /api/products/{sku}}.
     */
    public ApiCallResult<ProductDetailResponse> getProduct(String sku) {
        var path = ApiPaths.productBySku(sku);
        return sendForResult(buildRequest("GET", path, Map.of(), null), ProductDetailResponse.class);
    }

    /**
     * Calls {@code POST /api/pricing/quote} using {@link PriceQuoteRequest} and parses {@link PriceQuoteResponse}.
     */
    public ApiCallResult<PriceQuoteResponse> quotePricing(PriceQuoteRequest quoteRequest) {
        Objects.requireNonNull(quoteRequest, "quoteRequest");
        var request = buildRequest("POST", ApiPaths.PRICING_QUOTE, Map.of(), quoteRequest);
        return sendForResult(request, PriceQuoteResponse.class);
    }

    /**
     * Calls {@code GET /api/inventory/{sku}}.
     */
    public ApiCallResult<InventoryStatusResponse> getInventory(String sku) {
        var path = ApiPaths.inventoryBySku(sku);
        return sendForResult(buildRequest("GET", path, Map.of(), null), InventoryStatusResponse.class);
    }

    /**
     * Calls {@code POST /api/inventory/reserve}.
     */
    public ApiCallResult<InventoryReserveResponse> reserveStock(InventoryReserveRequest reserveRequest) {
        Objects.requireNonNull(reserveRequest, "reserveRequest");
        var request = buildRequest("POST", ApiPaths.INVENTORY_RESERVE, Map.of(), reserveRequest);
        return sendForResult(request, InventoryReserveResponse.class);
    }

    /**
     * Calls {@code POST /api/orders} without an {@code Idempotency-Key} header.
     */
    public ApiCallResult<OrderResponse> submitOrder(CreateOrderRequest orderRequest) {
        return submitOrder(orderRequest, null);
    }

    /**
     * Calls {@code POST /api/orders} with {@link CreateOrderRequest} and optional {@code Idempotency-Key}.
     */
    public ApiCallResult<OrderResponse> submitOrder(
            CreateOrderRequest orderRequest,
            @Nullable String idempotencyKey
    ) {
        Objects.requireNonNull(orderRequest, "orderRequest");
        var headers = ClientHttpCodec.idempotencyHeader(idempotencyKey);
        var request = buildRequest("POST", ApiPaths.ORDERS, headers, orderRequest);
        return sendForResult(request, OrderResponse.class);
    }

    /**
     * Calls {@code GET /api/orders/{orderId}}.
     */
    public ApiCallResult<OrderResponse> getOrderById(String orderId) {
        var path = ApiPaths.orderById(orderId);
        return sendForResult(buildRequest("GET", path, Map.of(), null), OrderResponse.class);
    }

    /**
     * Calls {@code GET /api/health} and parses {@link HealthMetadataResponse} on 2xx.
     */
    public ApiCallResult<HealthMetadataResponse> checkHealth() {
        var request = buildRequest("GET", ApiPaths.HEALTH, Map.of(), null);
        return sendForResult(request, HealthMetadataResponse.class);
    }

    /**
     * Calls {@code POST /actuator/shutdown} to initiate graceful Spring Boot shutdown.
     */
    public ApiCallResult<String> shutdown() {
        var request = buildRequest("POST", ApiPaths.ACTUATOR_SHUTDOWN, Map.of(), Map.of());
        return sendRawForResult(request);
    }

    // -------------------------------------------------------------------------
    // Scenario Execution Helpers
    // -------------------------------------------------------------------------

    /**
     * Executes a {@link BranchScenarioTemplate} against the target server, dispatching through its
     * typed response model so {@link ApiCallResult#body()} holds the deserialized domain DTO on 2xx
     * and {@link ApiCallResult#errorBody()} holds {@code ApiErrorResponse} on 4xx.
     */
    public ApiCallResult<?> executeScenario(BranchScenarioTemplate template) {
        Objects.requireNonNull(template, "template");
        var request = buildRequest(
                template.httpMethod(),
                template.requestPath(),
                template.headers(),
                template.requestBody()
        );
        return switch (template) {
            case CatalogScenarioTemplate catalogTemplate -> switch (catalogTemplate) {
                case CatalogFastHotListScenario ignored -> sendForResult(request, CatalogPageResponse.class);
                case CatalogFilteredSortedScenario ignored -> sendForResult(request, CatalogPageResponse.class);
                case ProductDetailActiveScenario ignored -> sendForResult(request, ProductDetailResponse.class);
                case ProductDetailDiscontinuedScenario ignored -> sendForResult(request, ProductDetailResponse.class);
                case ProductNotFoundScenario ignored -> sendForResult(request, ProductDetailResponse.class);
            };
            case PricingQuoteScenarioTemplate ignored -> sendForResult(request, PriceQuoteResponse.class);
            case InventoryScenarioTemplate inventoryTemplate -> switch (inventoryTemplate) {
                case InventoryInStockScenario ignored -> sendForResult(request, InventoryStatusResponse.class);
                case InventoryLowStockAlertScenario ignored -> sendForResult(request, InventoryStatusResponse.class);
                case ReserveFullScenario ignored -> sendForResult(request, InventoryReserveResponse.class);
                case ReservePartialAllowedScenario ignored -> sendForResult(request, InventoryReserveResponse.class);
                case ReserveOutOfStockScenario ignored -> sendForResult(request, InventoryReserveResponse.class);
            };
            case OrderScenarioTemplate ignored -> sendForResult(request, OrderResponse.class);
        };
    }

    /**
     * Executes a {@link BranchScenarioTemplate} and returns a raw-string {@link ApiCallResult}
     * carrying raw body + parsed {@code ExecutionBranch} and {@code ApiErrorResponse} metadata.
     */
    public ApiCallResult<String> executeScenarioRaw(BranchScenarioTemplate template) {
        Objects.requireNonNull(template, "template");
        var request = buildRequest(
                template.httpMethod(),
                template.requestPath(),
                template.headers(),
                template.requestBody()
        );
        return sendRawForResult(request);
    }

    // -------------------------------------------------------------------------
    // Core Request Construction & Transport Execution
    // -------------------------------------------------------------------------

    public HttpRequest buildRequest(
            String method,
            String pathAndQuery,
            @Nullable Map<String, String> headers,
            @Nullable Object requestBody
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

    public <T> ApiCallResult<T> sendForResult(HttpRequest request, Class<T> responseType) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(responseType, "responseType");
        var raw = sendRawForResult(request);
        return ClientHttpCodec.toTypedCallResult(objectMapper, raw, responseType);
    }

    public ApiCallResult<String> sendRawForResult(HttpRequest request) {
        Objects.requireNonNull(request, "request");
        ensureOpen();
        var startNanos = System.nanoTime();
        try {
            var response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            var durationNanos = Math.max(1L, System.nanoTime() - startNanos);
            return ClientHttpCodec.toRawCallResult(objectMapper, response, durationNanos);
        } catch (IOException ex) {
            throw new UncheckedIOException("HTTP request failed for " + request.method() + " " + request.uri(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during HTTP request to " + request.uri(), ex);
        }
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException("StoreApiClient is already closed for baseUri=" + baseUri);
        }
    }

    private static HttpClient buildDefaultHttpClient(Duration connectTimeout) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
    }

    private static Duration requirePositiveDuration(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " must be positive, got: " + duration);
        }
        return duration;
    }

    /**
     * Fluent builder for customizing timeouts, {@link HttpClient}, and {@link ObjectMapper}
     * (e.g., short connect/request timeouts for cold-start TTFR polling).
     */
    public static final class Builder {

        private final URI normalizedBaseUri;
        private Duration connectTimeout = DEFAULT_CONNECT_TIMEOUT;
        private Duration requestTimeout = DEFAULT_REQUEST_TIMEOUT;
        private @Nullable HttpClient httpClient;
        private ObjectMapper objectMapper = ContractJson.mapper();
        private @Nullable Boolean closeHttpClientOnClose;

        private Builder(URI baseUri) {
            this.normalizedBaseUri = ClientUris.normalizeBaseUri(baseUri);
        }

        public Builder connectTimeout(Duration connectTimeout) {
            this.connectTimeout = requirePositiveDuration(connectTimeout, "connectTimeout");
            return this;
        }

        public Builder requestTimeout(Duration requestTimeout) {
            this.requestTimeout = requirePositiveDuration(requestTimeout, "requestTimeout");
            return this;
        }

        public Builder httpClient(HttpClient httpClient) {
            this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
            return this;
        }

        public Builder objectMapper(ObjectMapper objectMapper) {
            this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
            return this;
        }

        public Builder closeHttpClientOnClose(boolean closeHttpClientOnClose) {
            this.closeHttpClientOnClose = closeHttpClientOnClose;
            return this;
        }

        public StoreApiClient build() {
            var configuredClient = httpClient;
            var ownsClient = (configuredClient == null);
            var effectiveClient = configuredClient != null ? configuredClient : buildDefaultHttpClient(connectTimeout);
            var effectiveConnectTimeout = ownsClient
                    ? connectTimeout
                    : effectiveClient.connectTimeout().orElse(connectTimeout);
            var shouldClose = closeHttpClientOnClose != null ? closeHttpClientOnClose : ownsClient;
            return new StoreApiClient(
                    normalizedBaseUri,
                    effectiveClient,
                    objectMapper,
                    effectiveConnectTimeout,
                    requestTimeout,
                    shouldClose
            );
        }
    }
}
