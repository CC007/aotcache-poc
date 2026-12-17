package com.example.aotcache.client;

import com.example.aotcache.client.workload.BranchDistributionSpec;
import com.example.aotcache.client.workload.BranchScenarioTemplate;
import com.example.aotcache.client.workload.CatalogQueryParams;
import com.example.aotcache.client.workload.SampledBranchScenario;
import com.example.aotcache.client.workload.ScenarioRequest;
import com.example.aotcache.client.workload.StoreFixtureConventions;
import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.OrderCreateRequest;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.contract.QuoteLineBreakdown;
import com.example.aotcache.contract.QuoteLineItemRequest;
import com.example.aotcache.contract.QuoteRequest;
import com.example.aotcache.contract.QuoteResponse;
import com.example.aotcache.contract.ReservationStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreApiClientResultAndEndpointsTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-07-01T12:00:00Z");

    private final ObjectMapper mapper = ContractJson.mapper();
    private final Map<String, OrderResponse> persistedOrdersByIdemKey = new ConcurrentHashMap<>();
    private final Map<String, OrderResponse> persistedOrdersById = new ConcurrentHashMap<>();
    private HttpServer server;
    private StoreApiClient client;

    @BeforeEach
    void setUp() throws IOException {
        OrderResponse seededReplayOrder = sampleOrderResponse(
                "ORD-SEED-0001",
                StoreFixtureConventions.SEEDED_REPLAY_IDEMPOTENCY_KEY,
                true,
                "cust-ord-seed-0001",
                CustomerTier.STANDARD,
                false
        );
        persistedOrdersByIdemKey.put(StoreFixtureConventions.SEEDED_REPLAY_IDEMPOTENCY_KEY, seededReplayOrder);
        persistedOrdersByIdemKey.put(
                com.example.aotcache.client.scenario.template.BranchScenarioTemplate.SEED_REPLAY_IDEMPOTENCY_KEY,
                seededReplayOrder
        );
        for (int idx = 1; idx <= StoreFixtureConventions.SEEDED_ORDER_COUNT; idx++) {
            String orderId = StoreFixtureConventions.formatSeededOrderId(idx);
            persistedOrdersById.put(
                    orderId,
                    sampleOrderResponse(orderId, "idem-" + orderId, false, "cust-seed", CustomerTier.STANDARD, false)
            );
        }

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext(ApiPaths.PRODUCTS, this::handleProducts);
        server.createContext(ApiPaths.PRICING_QUOTE, this::handlePricingQuote);
        server.createContext("/api/inventory", this::handleInventory);
        server.createContext(ApiPaths.ORDERS, this::handleOrders);

        server.createContext(ApiPaths.HEALTH, exchange -> {
            HealthMetadataResponse health = new HealthMetadataResponse(
                    "UP",
                    1_780_000_000_000L,
                    98_765_432L,
                    1_780_000_000_120L,
                    "27",
                    true,
                    List.of("-XX:AOTCache=store-app.aot")
            );
            respondJson(exchange, 200, null, health);
        });

        server.createContext(ApiPaths.ACTUATOR_SHUTDOWN, exchange -> {
            if (!"POST".equals(exchange.getRequestMethod())) {
                respondJson(exchange, 405, null, Map.of("message", "Method Not Allowed"));
                return;
            }
            respondJson(exchange, 200, null, Map.of("message", "Shutting down, bye..."));
        });

        server.createContext("/api/slow", exchange -> {
            try {
                Thread.sleep(350L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            respondJson(exchange, 200, null, Map.of("status", "delayed"));
        });

        server.start();
        client = StoreApiClient.forPort(server.getAddress().getPort());
    }

    @AfterEach
    void tearDown() {
        if (client != null) {
            client.close();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void exercisesEveryTypedStoreEndpointWithHeadersStatusAndPositiveDurationNanos() {
        // 1. GET /api/products (hot list)
        ApiCallResult<CatalogPageResponse> hotList = client.getProducts();
        assertThat(hotList.statusCode()).isEqualTo(200);
        assertThat(hotList.is2xxSuccessful()).isTrue();
        assertThat(hotList.is4xxClientError()).isFalse();
        assertThat(hotList.isError()).isFalse();
        assertThat(hotList.executionBranch()).contains(ExecutionBranch.CATALOG_FAST_HOT_LIST);
        assertThat(hotList.body()).isPresent();
        assertThat(hotList.requireBody().hotList()).isTrue();
        assertThat(hotList.errorBody()).isEmpty();
        assertThat(hotList.durationNanos()).isPositive();
        assertThat(hotList.duration()).isPositive();
        assertThat(hotList.durationMillis()).isPositive();

        // 2. GET /api/products (filtered & sorted)
        ApiCallResult<CatalogPageResponse> filtered = client.getProducts(
                CatalogQueryParams.filtered(
                        "ELECTRONICS",
                        new BigDecimal("10.00"),
                        new BigDecimal("500.00"),
                        ProductSort.PRICE_ASC,
                        0,
                        10
                )
        );
        assertThat(filtered.statusCode()).isEqualTo(200);
        assertThat(filtered.executionBranch()).contains(ExecutionBranch.CATALOG_FILTERED_SORTED);
        assertThat(filtered.requireBody().hotList()).isFalse();
        assertThat(filtered.requireBody().sort()).isEqualTo(ProductSort.PRICE_ASC);

        // 3. GET /api/products/{sku} (active & discontinued)
        ApiCallResult<ProductDetailResponse> activeDetail = client.getProduct("SKU-0001");
        assertThat(activeDetail.statusCode()).isEqualTo(200);
        assertThat(activeDetail.executionBranch()).contains(ExecutionBranch.PRODUCT_DETAIL_ACTIVE);
        assertThat(activeDetail.requireBody().status()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(activeDetail.durationNanos()).isPositive();

        ApiCallResult<ProductDetailResponse> discontinuedDetail =
                client.getProduct(StoreFixtureConventions.DEFAULT_DISCONTINUED_SKU);
        assertThat(discontinuedDetail.statusCode()).isEqualTo(200);
        assertThat(discontinuedDetail.executionBranch()).contains(ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED);
        assertThat(discontinuedDetail.requireBody().status()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(discontinuedDetail.requireBody().replacementSkus()).containsExactly("SKU-0001", "SKU-0002");

        // 4. POST /api/pricing/quote (PriceQuoteRequest & QuoteRequest)
        ApiCallResult<PriceQuoteResponse> vipPriceQuote = client.quotePricing(new PriceQuoteRequest(
                "cust-vip-1",
                CustomerTier.VIP,
                null,
                List.of(new QuoteItemRequest("SKU-0001", 2))
        ));
        assertThat(vipPriceQuote.statusCode()).isEqualTo(200);
        assertThat(vipPriceQuote.executionBranch()).contains(ExecutionBranch.QUOTE_VIP_TIER);
        assertThat(vipPriceQuote.requireBody().customerTier()).isEqualTo(CustomerTier.VIP);
        assertThat(vipPriceQuote.durationNanos()).isPositive();

        ApiCallResult<QuoteResponse> promoQuote = client.quotePricing(new QuoteRequest(
                "cust-promo-1",
                CustomerTier.STANDARD,
                StoreFixtureConventions.VALID_PROMO_SAVE10,
                List.of(new QuoteLineItemRequest("SKU-0001", 2))
        ));
        assertThat(promoQuote.statusCode()).isEqualTo(200);
        assertThat(promoQuote.executionBranch()).contains(ExecutionBranch.QUOTE_PROMO_APPLIED);
        assertThat(promoQuote.requireBody().appliedPromoCode()).isEqualTo(StoreFixtureConventions.VALID_PROMO_SAVE10);

        // 5. GET /api/inventory/{sku} (in-stock & low-stock)
        ApiCallResult<InventoryStatusResponse> inStock = client.getInventory("SKU-0001");
        assertThat(inStock.statusCode()).isEqualTo(200);
        assertThat(inStock.executionBranch()).contains(ExecutionBranch.INVENTORY_IN_STOCK);
        assertThat(inStock.requireBody().lowStockAlert()).isFalse();
        assertThat(inStock.durationNanos()).isPositive();

        ApiCallResult<InventoryStatusResponse> lowStock =
                client.getInventory(StoreFixtureConventions.DEFAULT_LOW_STOCK_SKU);
        assertThat(lowStock.statusCode()).isEqualTo(200);
        assertThat(lowStock.executionBranch()).contains(ExecutionBranch.INVENTORY_LOW_STOCK_ALERT);
        assertThat(lowStock.requireBody().lowStockAlert()).isTrue();

        // 6. POST /api/inventory/reserve (full & partial)
        ApiCallResult<InventoryReserveResponse> reserveFull = client.reserveStock(
                new InventoryReserveRequest("SKU-0001", 2, false, "cust-r-1")
        );
        assertThat(reserveFull.statusCode()).isEqualTo(200);
        assertThat(reserveFull.executionBranch()).contains(ExecutionBranch.RESERVE_FULL);
        assertThat(reserveFull.requireBody().status()).isEqualTo(ReservationStatus.RESERVED_FULL);
        assertThat(reserveFull.durationNanos()).isPositive();

        ApiCallResult<InventoryReserveResponse> reservePartial = client.reserveStock(
                new InventoryReserveRequest("SKU-0001", 9_999, true, "cust-r-2")
        );
        assertThat(reservePartial.statusCode()).isEqualTo(200);
        assertThat(reservePartial.executionBranch()).contains(ExecutionBranch.RESERVE_PARTIAL_ALLOWED);
        assertThat(reservePartial.requireBody().status()).isEqualTo(ReservationStatus.RESERVED_PARTIAL);

        // 7. POST /api/orders (without key, with key, and idempotent replay)
        OrderCreateRequest stdOrderReq = new OrderCreateRequest(
                "cust-ord-1",
                CustomerTier.STANDARD,
                null,
                "tok_valid_01",
                false,
                List.of(new OrderItemRequest("SKU-0001", 1))
        );
        ApiCallResult<OrderResponse> orderNoKey = client.submitOrder(stdOrderReq);
        assertThat(orderNoKey.statusCode()).isEqualTo(201);
        assertThat(orderNoKey.executionBranch()).contains(ExecutionBranch.ORDER_CREATED_STANDARD);
        assertThat(orderNoKey.requireBody().idempotencyKey()).isNull();
        assertThat(orderNoKey.durationNanos()).isPositive();

        ApiCallResult<OrderResponse> orderWithKey = client.submitOrder(stdOrderReq, "idem-fresh-100");
        assertThat(orderWithKey.statusCode()).isEqualTo(201);
        assertThat(orderWithKey.executionBranch()).contains(ExecutionBranch.ORDER_CREATED_STANDARD);
        assertThat(orderWithKey.requireBody().idempotencyKey()).isEqualTo("idem-fresh-100");

        ApiCallResult<OrderResponse> orderReplay = client.submitOrder(stdOrderReq, "idem-fresh-100");
        assertThat(orderReplay.statusCode()).isEqualTo(200);
        assertThat(orderReplay.executionBranch()).contains(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY);
        assertThat(orderReplay.requireBody().idempotentReplay()).isTrue();

        CreateOrderRequest vipCreateReq = new CreateOrderRequest(
                "cust-vip-9",
                CustomerTier.PLATINUM,
                null,
                "tok_valid_09",
                true,
                List.of(new OrderItemRequest("SKU-0002", 1))
        );
        ApiCallResult<OrderResponse> vipOrder = client.submitOrder(vipCreateReq);
        assertThat(vipOrder.statusCode()).isEqualTo(201);
        assertThat(vipOrder.executionBranch()).contains(ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP);
        assertThat(vipOrder.requireBody().expedited()).isTrue();

        // 8. GET /api/orders/{orderId}
        String createdOrderId = orderWithKey.requireBody().orderId();
        ApiCallResult<OrderResponse> fetchedOrder = client.getOrderById(createdOrderId);
        assertThat(fetchedOrder.statusCode()).isEqualTo(200);
        assertThat(fetchedOrder.requireBody().orderId()).isEqualTo(createdOrderId);
        assertThat(fetchedOrder.durationNanos()).isPositive();

        // 9. GET /api/health & POST /actuator/shutdown
        ApiCallResult<HealthMetadataResponse> health = client.checkHealth();
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.executionBranch()).isEmpty();
        assertThat(health.requireBody().status()).isEqualTo("UP");
        assertThat(health.requireBody().javaVersion()).isEqualTo("27");
        assertThat(health.durationNanos()).isPositive();

        ApiCallResult<String> shutdownResult = client.shutdown();
        assertThat(shutdownResult.statusCode()).isEqualTo(200);
        assertThat(shutdownResult.executionBranch()).isEmpty();
        assertThat(shutdownResult.requireBody()).contains("Shutting down");
        assertThat(shutdownResult.durationNanos()).isPositive();
    }

    @Test
    void returnsErrorBodyAndExecutionBranchWithoutThrowingOnAll4xxDomainResponses() {
        // 400 Bad Request -> ORDER_VALIDATION_ERROR
        ApiCallResult<OrderResponse> badOrder = client.submitOrder(
                new OrderCreateRequest(
                        "",
                        CustomerTier.STANDARD,
                        null,
                        "",
                        false,
                        List.of(new OrderItemRequest("SKU-0001", 0))
                ),
                "idem-invalid-400"
        );
        assertThat(badOrder.statusCode()).isEqualTo(400);
        assertThat(badOrder.is2xxSuccessful()).isFalse();
        assertThat(badOrder.is4xxClientError()).isTrue();
        assertThat(badOrder.isError()).isTrue();
        assertThat(badOrder.body()).isEmpty();
        assertThat(badOrder.executionBranch()).contains(ExecutionBranch.ORDER_VALIDATION_ERROR);
        assertThat(badOrder.errorBody()).isPresent();
        assertThat(badOrder.requireErrorBody().errorCode()).isEqualTo("ORDER_VALIDATION_FAILED");
        assertThat(badOrder.requireErrorBody().branch()).isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR);
        assertThat(badOrder.durationNanos()).isPositive();
        assertThatThrownBy(badOrder::requireBody).isInstanceOf(IllegalStateException.class);

        // 404 Not Found -> PRODUCT_NOT_FOUND & missing order lookup
        ApiCallResult<ProductDetailResponse> missingProduct =
                client.getProduct(StoreFixtureConventions.DEFAULT_MISSING_SKU);
        assertThat(missingProduct.statusCode()).isEqualTo(404);
        assertThat(missingProduct.is4xxClientError()).isTrue();
        assertThat(missingProduct.body()).isEmpty();
        assertThat(missingProduct.executionBranch()).contains(ExecutionBranch.PRODUCT_NOT_FOUND);
        assertThat(missingProduct.requireErrorBody().errorCode()).isEqualTo("PRODUCT_NOT_FOUND");
        assertThat(missingProduct.durationNanos()).isPositive();

        ApiCallResult<OrderResponse> missingOrder =
                client.getOrderById(StoreFixtureConventions.DEFAULT_MISSING_ORDER_ID);
        assertThat(missingOrder.statusCode()).isEqualTo(404);
        assertThat(missingOrder.is4xxClientError()).isTrue();
        assertThat(missingOrder.body()).isEmpty();
        assertThat(missingOrder.requireErrorBody().errorCode()).isEqualTo("ORDER_NOT_FOUND");
        assertThat(missingOrder.durationNanos()).isPositive();

        // 409 Conflict -> RESERVE_OUT_OF_STOCK & ORDER_REJECTED_INSUFFICIENT_STOCK
        ApiCallResult<InventoryReserveResponse> oosReserve = client.reserveStock(
                new InventoryReserveRequest(StoreFixtureConventions.DEFAULT_OUT_OF_STOCK_SKU, 2, false, "cust-oos-1")
        );
        assertThat(oosReserve.statusCode()).isEqualTo(409);
        assertThat(oosReserve.is4xxClientError()).isTrue();
        assertThat(oosReserve.body()).isEmpty();
        assertThat(oosReserve.executionBranch()).contains(ExecutionBranch.RESERVE_OUT_OF_STOCK);
        assertThat(oosReserve.requireErrorBody().errorCode()).isEqualTo("OUT_OF_STOCK");
        assertThat(oosReserve.durationNanos()).isPositive();

        ApiCallResult<OrderResponse> oosOrder = client.submitOrder(
                new OrderCreateRequest(
                        "cust-oos-order",
                        CustomerTier.STANDARD,
                        null,
                        "tok_valid_1",
                        false,
                        List.of(new OrderItemRequest(StoreFixtureConventions.DEFAULT_OUT_OF_STOCK_SKU, 5))
                ),
                "idem-oos-409"
        );
        assertThat(oosOrder.statusCode()).isEqualTo(409);
        assertThat(oosOrder.is4xxClientError()).isTrue();
        assertThat(oosOrder.body()).isEmpty();
        assertThat(oosOrder.executionBranch()).contains(ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK);
        assertThat(oosOrder.requireErrorBody().errorCode()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(oosOrder.durationNanos()).isPositive();

        // 422 Unprocessable Entity -> QUOTE_PROMO_REJECTED
        ApiCallResult<QuoteResponse> rejectedPromo = client.quotePricing(new QuoteRequest(
                "cust-promo-422",
                CustomerTier.STANDARD,
                StoreFixtureConventions.EXPIRED_PROMO_CODE,
                List.of(new QuoteLineItemRequest("SKU-0001", 1))
        ));
        assertThat(rejectedPromo.statusCode()).isEqualTo(422);
        assertThat(rejectedPromo.is4xxClientError()).isTrue();
        assertThat(rejectedPromo.body()).isEmpty();
        assertThat(rejectedPromo.executionBranch()).contains(ExecutionBranch.QUOTE_PROMO_REJECTED);
        assertThat(rejectedPromo.requireErrorBody().errorCode()).isEqualTo("PROMO_REJECTED");
        assertThat(rejectedPromo.durationNanos()).isPositive();
    }

    @ParameterizedTest
    @EnumSource(BranchScenarioTemplate.class)
    void executesAllTwentyWorkloadBranchScenarioTemplatesWithExpectedStatusAndBranchHeader(
            BranchScenarioTemplate template
    ) {
        ApiCallResult<?> defaultResult = client.executeScenario(template);
        assertThat(defaultResult.statusCode()).isEqualTo(template.branch().expectedHttpStatus());
        assertThat(defaultResult.executionBranch()).contains(template.branch());
        assertThat(defaultResult.durationNanos()).isPositive();

        if (template.branch().isSuccessStatus()) {
            assertThat(defaultResult.body()).isPresent();
            assertThat(defaultResult.errorBody()).isEmpty();
        } else {
            assertThat(defaultResult.body()).isEmpty();
            assertThat(defaultResult.errorBody()).isPresent();
            assertThat(defaultResult.requireErrorBody().branch()).isEqualTo(template.branch());
        }

        ApiCallResult<?> seededResult = client.executeScenario(template, new SplittableRandom(777L), 42L);
        assertThat(seededResult.statusCode()).isEqualTo(template.branch().expectedHttpStatus());
        assertThat(seededResult.executionBranch()).contains(template.branch());
        assertThat(seededResult.durationNanos()).isPositive();
    }

    @Test
    void executesSampledSequenceOrderLookupsAndSealedScenarioTemplates() {
        List<SampledBranchScenario> sampledSequence =
                BranchDistributionSpec.canonical().sampleScenarioSequence(0xBEEFL, 30);
        for (SampledBranchScenario step : sampledSequence) {
            ApiCallResult<?> result = client.executeScenario(step);
            assertThat(result.statusCode()).isEqualTo(step.branch().expectedHttpStatus());
            assertThat(result.executionBranch()).contains(step.branch());
            assertThat(result.durationNanos()).isPositive();
        }

        // Order lookup scenario requests (200 & 404)
        ScenarioRequest.OrderLookupScenarioRequest foundLookup =
                BranchScenarioTemplate.seededOrderLookupRequest(new SplittableRandom(12L));
        ApiCallResult<?> foundResult = client.executeScenarioRequest(foundLookup);
        assertThat(foundResult.statusCode()).isEqualTo(200);
        assertThat(foundResult.body()).isPresent();

        ScenarioRequest.OrderLookupScenarioRequest missingLookup =
                BranchScenarioTemplate.missingOrderLookupRequest();
        ApiCallResult<?> missingResult = client.executeScenarioRequest(missingLookup);
        assertThat(missingResult.statusCode()).isEqualTo(404);
        assertThat(missingResult.errorBody()).isPresent();

        // Also verify scenario.template.BranchScenarioTemplate execution across all 20 branches
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            var altTemplate = com.example.aotcache.client.scenario.BranchDistributionSpec.templateFor(branch, 1);
            ApiCallResult<String> altResult = client.executeScenarioForResult(altTemplate);
            assertThat(altResult.statusCode()).isEqualTo(branch.expectedHttpStatus());
            assertThat(altResult.executionBranch()).contains(branch);
            assertThat(altResult.durationNanos()).isPositive();
        }
    }

    @Test
    void supportsCustomizableBuilderTimeoutsAndAutoCloseableLifecycle() {
        int port = server.getAddress().getPort();

        // 1. Custom fast request timeout triggers UncheckedIOException wrapping HttpTimeoutException on slow endpoint
        try (StoreApiClient fastTimeoutClient = StoreApiClient.builderForPort(port)
                .connectTimeout(Duration.ofMillis(500))
                .requestTimeout(Duration.ofMillis(75))
                .build()) {
            assertThat(fastTimeoutClient.connectTimeout()).isEqualTo(Duration.ofMillis(500));
            assertThat(fastTimeoutClient.requestTimeout()).isEqualTo(Duration.ofMillis(75));
            assertThat(fastTimeoutClient.isClosed()).isFalse();

            var slowReq = fastTimeoutClient.buildRequest("GET", "/api/slow", Map.of(), null);
            assertThatThrownBy(() -> fastTimeoutClient.sendRawForResult(slowReq))
                    .isInstanceOf(UncheckedIOException.class)
                    .hasCauseInstanceOf(HttpTimeoutException.class);
        }

        // 2. Calling a closed client fails deterministically with IllegalStateException
        StoreApiClient ownedClient = StoreApiClient.forPort(port, Duration.ofSeconds(2), Duration.ofSeconds(2));
        assertThat(ownedClient.checkHealth().statusCode()).isEqualTo(200);
        ownedClient.close();
        ownedClient.close(); // idempotent close
        assertThat(ownedClient.isClosed()).isTrue();
        assertThatThrownBy(ownedClient::checkHealth)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already closed");

        // 3. Externally supplied HttpClient is not closed by default when wrapper closes
        try (HttpClient sharedHttpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build()) {
            StoreApiClient borrowedWrapper = StoreApiClient.builder(URI.create("http://127.0.0.1:" + port))
                    .httpClient(sharedHttpClient)
                    .objectMapper(mapper)
                    .requestTimeout(Duration.ofSeconds(3))
                    .build();
            assertThat(borrowedWrapper.checkHealth().statusCode()).isEqualTo(200);
            borrowedWrapper.close();
            assertThat(borrowedWrapper.isClosed()).isTrue();

            // Shared HttpClient remains usable by a second StoreApiClient
            try (StoreApiClient secondWrapper = new StoreApiClient(
                    URI.create("http://127.0.0.1:" + port),
                    sharedHttpClient,
                    mapper,
                    Duration.ofSeconds(3)
            )) {
                assertThat(secondWrapper.checkHealth().statusCode()).isEqualTo(200);
            }
        }

        // 4. Rejects non-positive timeouts and non-positive ApiCallResult durationNanos
        assertThatThrownBy(() -> StoreApiClient.builderForPort(port).connectTimeout(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StoreApiClient.builderForPort(port).requestTimeout(Duration.ofMillis(-5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ApiCallResult<>(
                200,
                Optional.of("ok"),
                Optional.empty(),
                Optional.empty(),
                HttpHeaders.of(Map.of(), (k, v) -> true),
                "ok",
                0L
        )).isInstanceOf(IllegalArgumentException.class);
    }

    // -------------------------------------------------------------------------
    // Ephemeral HttpServer Stub Handlers Covering All 20 Branches + Lookups
    // -------------------------------------------------------------------------

    private void handleProducts(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getRawPath();
        if (ApiPaths.PRODUCTS.equals(path)) {
            String query = exchange.getRequestURI().getRawQuery();
            boolean filtered = query != null && (query.contains("category=")
                    || query.contains("minPrice=")
                    || query.contains("maxPrice=")
                    || query.contains("sort="));
            ExecutionBranch branch = filtered
                    ? ExecutionBranch.CATALOG_FILTERED_SORTED
                    : ExecutionBranch.CATALOG_FAST_HOT_LIST;
            CatalogPageResponse response = new CatalogPageResponse(
                    List.of(new ProductSummaryResponse(
                            "SKU-0001",
                            "Pro Wireless Mouse",
                            "ELECTRONICS",
                            new BigDecimal("79.99"),
                            ProductStatus.ACTIVE,
                            true,
                            95,
                            450
                    )),
                    1L,
                    filtered ? "ELECTRONICS" : null,
                    filtered ? new BigDecimal("10.00") : null,
                    filtered ? new BigDecimal("500.00") : null,
                    filtered ? ProductSort.PRICE_ASC : ProductSort.POPULARITY,
                    !filtered
            );
            respondJson(exchange, 200, branch, response);
            return;
        }

        String sku = decodeTail(path, ApiPaths.PRODUCTS + "/");
        if (isMissingSku(sku)) {
            respondError(exchange, 404, ExecutionBranch.PRODUCT_NOT_FOUND, "PRODUCT_NOT_FOUND", "Unknown SKU: " + sku);
        } else if (isDiscontinuedSku(sku)) {
            ProductDetailResponse detail = new ProductDetailResponse(
                    sku,
                    "Legacy Dock",
                    "Discontinued generation dock",
                    "ELECTRONICS",
                    new BigDecimal("89.99"),
                    ProductStatus.DISCONTINUED,
                    false,
                    30,
                    0,
                    false,
                    List.of("SKU-0001", "SKU-0002")
            );
            respondJson(exchange, 200, ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED, detail);
        } else {
            ProductDetailResponse detail = new ProductDetailResponse(
                    sku,
                    "Active Retail Product",
                    "In-stock active item",
                    "ELECTRONICS",
                    new BigDecimal("129.99"),
                    ProductStatus.ACTIVE,
                    true,
                    90,
                    500,
                    false,
                    List.of()
            );
            respondJson(exchange, 200, ExecutionBranch.PRODUCT_DETAIL_ACTIVE, detail);
        }
    }

    private void handlePricingQuote(HttpExchange exchange) throws IOException {
        byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
        PriceQuoteRequest req = mapper.readValue(bodyBytes, PriceQuoteRequest.class);
        String promo = req.promoCode();

        if (promo != null && !promo.isBlank()) {
            if (promo.startsWith("EXPIRED")
                    || promo.startsWith("INVALID")
                    || promo.startsWith("MINSPEND")
                    || StoreFixtureConventions.REJECTED_PROMO_CODES.contains(promo)) {
                respondError(
                        exchange,
                        422,
                        ExecutionBranch.QUOTE_PROMO_REJECTED,
                        "PROMO_REJECTED",
                        "Rejected promo code: " + promo
                );
                return;
            }
            respondQuote(exchange, req, ExecutionBranch.QUOTE_PROMO_APPLIED, promo);
            return;
        }

        // Bulk discount triggered at >= 6 units (covering both workload >= 10 and scenario.template >= 6)
        boolean hasBulk = req.items().stream().anyMatch(item -> item.quantity() >= 6);
        if (hasBulk && (req.customerTier() == null || req.customerTier() == CustomerTier.STANDARD)) {
            respondQuote(exchange, req, ExecutionBranch.QUOTE_BULK_DISCOUNT, null);
            return;
        }

        if (req.customerTier() != null && req.customerTier().isVipOrHigher()) {
            respondQuote(exchange, req, ExecutionBranch.QUOTE_VIP_TIER, null);
            return;
        }

        respondQuote(exchange, req, ExecutionBranch.QUOTE_STANDARD, null);
    }

    private void respondQuote(
            HttpExchange exchange,
            PriceQuoteRequest req,
            ExecutionBranch branch,
            String appliedPromo
    ) throws IOException {
        PriceQuoteResponse payload = new PriceQuoteResponse(
                req.customerId(),
                req.customerTier(),
                appliedPromo,
                branch,
                List.of(new QuoteLineBreakdown(
                        req.items().getFirst().sku(),
                        "Quoted Item",
                        req.items().getFirst().quantity(),
                        new BigDecimal("50.00"),
                        new BigDecimal("100.00"),
                        BigDecimal.ZERO,
                        new BigDecimal("100.00")
                )),
                new BigDecimal("100.00"),
                branch == ExecutionBranch.QUOTE_VIP_TIER ? new BigDecimal("10.00") : BigDecimal.ZERO,
                appliedPromo != null ? new BigDecimal("10.00") : BigDecimal.ZERO,
                branch == ExecutionBranch.QUOTE_BULK_DISCOUNT ? new BigDecimal("8.00") : BigDecimal.ZERO,
                new BigDecimal("5.99"),
                new BigDecimal("7.50"),
                new BigDecimal("103.49"),
                "USD",
                FIXED_INSTANT
        );
        respondJson(exchange, 200, branch, payload);
    }

    private void handleInventory(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getRawPath();
        if (ApiPaths.INVENTORY_RESERVE.equals(path)) {
            InventoryReserveRequest req = mapper.readValue(
                    exchange.getRequestBody().readAllBytes(),
                    InventoryReserveRequest.class
            );
            if (isOutOfStockSku(req.sku()) || (!req.allowPartial() && req.requestedQuantity() > 1_000)) {
                respondError(
                        exchange,
                        409,
                        ExecutionBranch.RESERVE_OUT_OF_STOCK,
                        "OUT_OF_STOCK",
                        "Insufficient stock for " + req.sku()
                );
                return;
            }
            if (req.allowPartial() && (isLowOrScarceSku(req.sku()) || req.requestedQuantity() >= 50)) {
                InventoryReserveResponse partial = new InventoryReserveResponse(
                        "res-partial-1",
                        req.sku(),
                        req.requestedQuantity(),
                        2,
                        0,
                        ReservationStatus.RESERVED_PARTIAL,
                        FIXED_INSTANT.plusSeconds(600)
                );
                respondJson(exchange, 200, ExecutionBranch.RESERVE_PARTIAL_ALLOWED, partial);
                return;
            }
            InventoryReserveResponse full = new InventoryReserveResponse(
                    "res-full-1",
                    req.sku(),
                    req.requestedQuantity(),
                    req.requestedQuantity(),
                    500,
                    ReservationStatus.RESERVED_FULL,
                    FIXED_INSTANT.plusSeconds(600)
            );
            respondJson(exchange, 200, ExecutionBranch.RESERVE_FULL, full);
            return;
        }

        String sku = decodeTail(path, "/api/inventory/");
        boolean lowStock = isLowOrScarceSku(sku);
        ExecutionBranch branch = lowStock
                ? ExecutionBranch.INVENTORY_LOW_STOCK_ALERT
                : ExecutionBranch.INVENTORY_IN_STOCK;
        InventoryStatusResponse status = new InventoryStatusResponse(
                sku,
                lowStock ? 3 : 800,
                1,
                10,
                lowStock,
                FIXED_INSTANT
        );
        respondJson(exchange, 200, branch, status);
    }

    private void handleOrders(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getRawPath();
        if ("GET".equals(exchange.getRequestMethod()) && path.startsWith(ApiPaths.ORDERS + "/")) {
            String orderId = decodeTail(path, ApiPaths.ORDERS + "/");
            OrderResponse found = persistedOrdersById.get(orderId);
            if (found == null) {
                respondError(exchange, 404, null, "ORDER_NOT_FOUND", "Order not found: " + orderId);
            } else {
                respondJson(exchange, 200, null, found);
            }
            return;
        }

        String idemKey = exchange.getRequestHeaders().getFirst(ApiHeaders.IDEMPOTENCY_KEY);
        OrderCreateRequest req = mapper.readValue(
                exchange.getRequestBody().readAllBytes(),
                OrderCreateRequest.class
        );

        if (idemKey != null && !idemKey.isBlank()) {
            OrderResponse existing = persistedOrdersByIdemKey.get(idemKey);
            if (existing != null) {
                OrderResponse replayed = sampleOrderResponse(
                        existing.orderId(),
                        idemKey,
                        true,
                        existing.customerId(),
                        existing.customerTier(),
                        existing.expedited()
                );
                respondJson(exchange, 200, ExecutionBranch.ORDER_IDEMPOTENT_REPLAY, replayed);
                return;
            }
        }

        boolean invalid = req.customerId() == null
                || req.customerId().isBlank()
                || req.paymentToken() == null
                || req.paymentToken().isBlank()
                || req.items().isEmpty()
                || req.items().stream().anyMatch(i -> i.quantity() <= 0 || i.sku() == null || i.sku().isBlank());
        if (invalid) {
            respondError(
                    exchange,
                    400,
                    ExecutionBranch.ORDER_VALIDATION_ERROR,
                    "ORDER_VALIDATION_FAILED",
                    "Invalid order request payload"
            );
            return;
        }

        boolean insufficientStock = req.items().stream()
                .anyMatch(item -> isOutOfStockSku(item.sku()) || item.quantity() >= 1_000);
        if (insufficientStock) {
            respondError(
                    exchange,
                    409,
                    ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                    "INSUFFICIENT_STOCK",
                    "Insufficient stock to fulfill order"
            );
            return;
        }

        ExecutionBranch branch = (req.expeditedShipping()
                && req.customerTier() != null
                && req.customerTier().isVipOrHigher())
                ? ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP
                : ExecutionBranch.ORDER_CREATED_STANDARD;

        String orderId = "ORD-" + (10_000 + persistedOrdersById.size() + 1);
        OrderResponse created = sampleOrderResponse(
                orderId,
                (idemKey == null || idemKey.isBlank()) ? null : idemKey,
                false,
                req.customerId(),
                req.customerTier(),
                req.expeditedShipping()
        );
        persistedOrdersById.put(orderId, created);
        if (idemKey != null && !idemKey.isBlank()) {
            persistedOrdersByIdemKey.put(idemKey, created);
        }
        respondJson(exchange, 201, branch, created);
    }

    private static OrderResponse sampleOrderResponse(
            String orderId,
            String idempotencyKey,
            boolean replay,
            String customerId,
            CustomerTier tier,
            boolean expedited
    ) {
        return new OrderResponse(
                orderId,
                idempotencyKey,
                replay,
                customerId,
                tier,
                OrderStatus.CONFIRMED,
                expedited,
                expedited ? 50 : 10,
                List.of(new OrderLineResponse(
                        "SKU-0001",
                        "Pro Wireless Mouse",
                        1,
                        new BigDecimal("79.99"),
                        new BigDecimal("79.99")
                )),
                new BigDecimal("79.99"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("6.40"),
                new BigDecimal("86.39"),
                FIXED_INSTANT
        );
    }

    private static boolean isMissingSku(String sku) {
        if (sku.startsWith("SKU-MISSING")) {
            return true;
        }
        int num = tryParseNumericSku(sku);
        return num >= StoreFixtureConventions.MISSING_SKU_START;
    }

    private static boolean isDiscontinuedSku(String sku) {
        if (sku.startsWith("SKU-DISC")) {
            return true;
        }
        int num = tryParseNumericSku(sku);
        return num >= StoreFixtureConventions.DISCONTINUED_SKU_START
                && num <= StoreFixtureConventions.DISCONTINUED_SKU_END;
    }

    private static boolean isOutOfStockSku(String sku) {
        if (sku.startsWith("SKU-OOS")) {
            return true;
        }
        int num = tryParseNumericSku(sku);
        return num >= StoreFixtureConventions.OUT_OF_STOCK_SKU_START
                && num <= StoreFixtureConventions.OUT_OF_STOCK_SKU_END;
    }

    private static boolean isLowOrScarceSku(String sku) {
        if (sku.startsWith("SKU-LOW") || sku.startsWith("SKU-SCARCE")) {
            return true;
        }
        int num = tryParseNumericSku(sku);
        return num >= StoreFixtureConventions.LOW_STOCK_SKU_START
                && num <= StoreFixtureConventions.PARTIAL_STOCK_SKU_END;
    }

    private static int tryParseNumericSku(String sku) {
        if (sku != null && sku.startsWith("SKU-")) {
            try {
                return Integer.parseInt(sku.substring("SKU-".length()));
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    private static String decodeTail(String rawPath, String prefix) {
        return URLDecoder.decode(rawPath.substring(prefix.length()), StandardCharsets.UTF_8);
    }

    private void respondError(
            HttpExchange exchange,
            int status,
            ExecutionBranch branch,
            String errorCode,
            String message
    ) throws IOException {
        ApiErrorResponse error = new ApiErrorResponse(
                errorCode,
                message,
                status,
                exchange.getRequestURI().getPath(),
                branch,
                FIXED_INSTANT,
                Map.of("code", errorCode)
        );
        respondJson(exchange, status, branch, error);
    }

    private void respondJson(HttpExchange exchange, int status, ExecutionBranch branch, Object payload)
            throws IOException {
        byte[] bytes = mapper.writeValueAsBytes(payload);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        if (branch != null) {
            exchange.getResponseHeaders().set(ApiHeaders.EXECUTION_BRANCH, branch.headerValue());
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
