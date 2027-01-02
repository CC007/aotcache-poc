package com.example.aotcache.client;

import com.example.aotcache.client.scenario.BranchDistributionSpec;
import com.example.aotcache.client.scenario.template.BranchScenarioTemplate;
import com.example.aotcache.client.utils.ClientHttpCodec;
import com.example.aotcache.client.utils.ClientUris;
import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.contract.QuoteLineBreakdown;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreApiClientTest {

    private final ObjectMapper mapper = ContractJson.mapper();
    private HttpServer server;
    private StoreApiClient client;

    @Test
    void pricingSkuConstraintIsVisibleToClientConsumers() throws NoSuchFieldException {
        var sku = QuoteItemRequest.class.getDeclaredField("sku");

        assertThat(sku.getAnnotation(NotBlank.class)).isNotNull();
    }

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext(ApiPaths.HEALTH, exchange -> {
            HealthMetadataResponse payload = new HealthMetadataResponse(
                    "UP",
                    1_780_000_000_000L,
                    123_456_789L,
                    1_780_000_000_250L,
                    "27",
                    "jdbc:h2:file:./build/data/store-db/retail",
                    "org.h2.Driver",
                    true,
                    List.of("-XX:AOTCache=store-app.aot")
            );
            respondJson(exchange, 200, null, payload);
        });

        server.createContext(ApiPaths.PRODUCTS, exchange -> {
            String query = exchange.getRequestURI().getQuery();
            ExecutionBranch branch = (query != null && query.contains("category="))
                    ? ExecutionBranch.CATALOG_FILTERED_SORTED
                    : ExecutionBranch.CATALOG_FAST_HOT_LIST;
            CatalogPageResponse page = new CatalogPageResponse(
                    List.of(new ProductSummaryResponse(
                            "SKU-HOT-001",
                            "Mechanical Keyboard",
                            "ELECTRONICS",
                            new BigDecimal("129.99"),
                            ProductStatus.ACTIVE,
                            true,
                            50,
                            12
                    )),
                    1L,
                    "ELECTRONICS",
                    new BigDecimal("25.00"),
                    new BigDecimal("500.00"),
                    ProductSort.PRICE_ASC,
                    false
            );
            respondJson(exchange, 200, branch, page);
        });

        server.createContext(ApiPaths.PRICING_QUOTE, exchange -> {
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            PriceQuoteRequest req = mapper.readValue(requestBody, PriceQuoteRequest.class);
            if ("EXPIRED99".equals(req.promoCode())) {
                ApiErrorResponse error = new ApiErrorResponse(
                        "PROMO_EXPIRED",
                        "Promo code EXPIRED99 has expired",
                        422,
                        ApiPaths.PRICING_QUOTE,
                        ExecutionBranch.QUOTE_PROMO_REJECTED,
                        Instant.parse("2026-06-12T10:15:30Z"),
                        Map.of("promoCode", "EXPIRED99")
                );
                respondJson(exchange, 422, ExecutionBranch.QUOTE_PROMO_REJECTED, error);
            } else {
                PriceQuoteResponse quote = new PriceQuoteResponse(
                        req.customerId(),
                        req.customerTier(),
                        req.promoCode(),
                        ExecutionBranch.QUOTE_STANDARD,
                        List.of(new QuoteLineBreakdown(
                                "SKU-HOT-001",
                                "Mechanical Keyboard",
                                1,
                                new BigDecimal("129.99"),
                                new BigDecimal("129.99"),
                                BigDecimal.ZERO,
                                new BigDecimal("129.99")
                        )),
                        new BigDecimal("129.99"),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        new BigDecimal("6.99"),
                        new BigDecimal("10.40"),
                        new BigDecimal("147.38"),
                        "USD",
                        Instant.parse("2026-06-12T10:15:30Z")
                );
                respondJson(exchange, 200, ExecutionBranch.QUOTE_STANDARD, quote);
            }
        });

        server.createContext(ApiPaths.ORDERS, exchange -> {
            String idemKey = exchange.getRequestHeaders().getFirst(ApiHeaders.IDEMPOTENCY_KEY);
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            CreateOrderRequest req = mapper.readValue(body, CreateOrderRequest.class);
            OrderResponse response = new OrderResponse(
                    "ord-1001",
                    idemKey,
                    false,
                    req.customerId(),
                    req.customerTier(),
                    OrderStatus.CONFIRMED,
                    req.expeditedShipping(),
                    10,
                    List.of(new OrderLineResponse(
                            "SKU-HOT-001",
                            "Mechanical Keyboard",
                            1,
                            new BigDecimal("129.99"),
                            new BigDecimal("129.99")
                    )),
                    new BigDecimal("129.99"),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    new BigDecimal("10.40"),
                    new BigDecimal("140.39"),
                    Instant.parse("2026-06-12T10:20:00Z")
            );
            respondJson(exchange, 201, ExecutionBranch.ORDER_CREATED_STANDARD, response);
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
    void probesHealthAndParsesTypedCatalogAndOrderResponses() {
        ApiCallResult<HealthMetadataResponse> health = client.checkHealth();
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.is2xxSuccessful()).isTrue();
        assertThat(health.executionBranch()).isEmpty();
        assertThat(health.body()).isPresent();
        assertThat(health.body().orElseThrow().status()).isEqualTo("UP");
        assertThat(health.body().orElseThrow().aotCacheActive()).isTrue();
        assertThat(health.durationNanos()).isPositive();

        ApiCallResult<CatalogPageResponse> catalog = client.getProducts(
                false,
                "ELECTRONICS",
                new BigDecimal("25.00"),
                new BigDecimal("500.00"),
                ProductSort.PRICE_ASC,
                0,
                20
        );
        assertThat(catalog.statusCode()).isEqualTo(200);
        assertThat(catalog.executionBranch()).contains(ExecutionBranch.CATALOG_FILTERED_SORTED);
        assertThat(catalog.body()).isPresent();
        assertThat(catalog.body().orElseThrow().items()).hasSize(1);

        CreateOrderRequest orderRequest = new CreateOrderRequest(
                "cust-55",
                CustomerTier.STANDARD,
                null,
                "tok_valid_55",
                false,
                List.of(new OrderItemRequest("SKU-HOT-001", 1))
        );
        ApiCallResult<OrderResponse> order = client.submitOrder(orderRequest, "idem-key-55");
        assertThat(order.statusCode()).isEqualTo(201);
        assertThat(order.executionBranch()).contains(ExecutionBranch.ORDER_CREATED_STANDARD);
        assertThat(order.body()).isPresent();
        assertThat(order.body().orElseThrow().idempotencyKey()).isEqualTo("idem-key-55");
    }

    @Test
    void executesScenarioTemplatesAndDeserializesStructuredErrorsOnNon2xx() {
        BranchScenarioTemplate rejectedQuoteScenario =
                BranchDistributionSpec.templateFor(ExecutionBranch.QUOTE_PROMO_REJECTED, 0);
        ApiCallResult<?> scenarioResponse = client.executeScenario(rejectedQuoteScenario);

        assertThat(scenarioResponse.statusCode()).isEqualTo(422);
        assertThat(scenarioResponse.is2xxSuccessful()).isFalse();
        assertThat(scenarioResponse.executionBranch()).contains(ExecutionBranch.QUOTE_PROMO_REJECTED);
        assertThat(scenarioResponse.body()).isEmpty();
        assertThat(scenarioResponse.errorBody()).isPresent();
        assertThat(scenarioResponse.errorBody().orElseThrow().errorCode()).isEqualTo("PROMO_EXPIRED");

        ApiCallResult<PriceQuoteResponse> typedErrorCall = client.quotePricing(new PriceQuoteRequest(
                "cust-99",
                CustomerTier.STANDARD,
                "EXPIRED99",
                List.of(new QuoteItemRequest("SKU-HOT-001", 1))
        ));
        assertThat(typedErrorCall.statusCode()).isEqualTo(422);
        assertThat(typedErrorCall.body()).isEmpty();
        assertThat(typedErrorCall.errorBody()).isPresent();
        assertThat(typedErrorCall.errorBody().orElseThrow().branch()).isEqualTo(ExecutionBranch.QUOTE_PROMO_REJECTED);
    }

    @Test
    void validatesBaseUriPortAndPureClientUtilityEnums() {
        assertThat(ClientUris.values()).isEmpty();
        assertThat(ClientHttpCodec.values()).isEmpty();

        assertThatThrownBy(() -> StoreApiClient.forPort(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoreApiClient(URI.create("/relative/only")))
                .isInstanceOf(IllegalArgumentException.class);

        try (StoreApiClient trailingSlashClient = new StoreApiClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "///")
        )) {
            assertThat(trailingSlashClient.baseUri().toString())
                    .isEqualTo("http://127.0.0.1:" + server.getAddress().getPort());
        }

        assertThat(ClientUris.encodePathSegment("SKU HOT/01"))
                .isEqualTo("SKU%20HOT%2F01");
        assertThat(ClientUris.catalogProductsPath(null, null, null, null, null, null, null))
                .isEqualTo("/api/products");
        assertThat(ClientUris.catalogProductsPath(
                true, "HOME & OFFICE", new BigDecimal("10.00"), null, ProductSort.PRICE_DESC, 1, 10))
                .isEqualTo("/api/products?featuredOnly=true&category=HOME+%26+OFFICE&minPrice=10.00&sort=PRICE_DESC&page=1&size=10");

        assertThat(ClientHttpCodec.idempotencyHeader("  ")).isEmpty();
        assertThat(ClientHttpCodec.idempotencyHeader("idem-1"))
                .containsEntry(ApiHeaders.IDEMPOTENCY_KEY, "idem-1");

        HttpHeaders headers = HttpHeaders.of(
                Map.of(ApiHeaders.EXECUTION_BRANCH, List.of("ORDER_CREATED_STANDARD")),
                (k, v) -> true
        );
        assertThat(ClientHttpCodec.extractExecutionBranch(headers))
                .contains(ExecutionBranch.ORDER_CREATED_STANDARD);

        HttpHeaders unknownBranchHeaders = HttpHeaders.of(
                Map.of(ApiHeaders.EXECUTION_BRANCH, List.of("UNKNOWN_BRANCH")),
                (k, v) -> true
        );
        assertThatThrownBy(() -> ClientHttpCodec.extractExecutionBranch(unknownBranchHeaders))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UNKNOWN_BRANCH");

        HttpRequest built = ClientHttpCodec.buildRequest(
                URI.create("http://127.0.0.1:8080"),
                Duration.ofSeconds(3),
                mapper,
                "POST",
                "api/orders",
                Map.of(ApiHeaders.IDEMPOTENCY_KEY, "idem-abc"),
                Map.of("sku", "SKU-1")
        );
        assertThat(built.uri()).isEqualTo(URI.create("http://127.0.0.1:8080/api/orders"));
        assertThat(built.headers().firstValue("Content-Type")).contains("application/json");
        assertThat(built.headers().firstValue(ApiHeaders.IDEMPOTENCY_KEY)).contains("idem-abc");
        assertThat(ClientHttpCodec.tryDeserializeError(mapper, "not-json")).isNull();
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
