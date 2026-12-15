package com.example.aotcache.benchmark;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.BranchDistributionSpec;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.OrderCreateRequest;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.contract.QuoteLineItemRequest;
import com.example.aotcache.contract.QuoteRequest;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Deterministic HTTP workload generator driving {@code N} sequential post-startup requests
 * sampled from {@link BranchDistributionSpec} against a live retail store server.
 *
 * <p>Given identical {@code seed} and {@code requestCount} values, two runs (e.g. {@code AOTCache OFF}
 * vs {@code AOTCache ON}) sample the exact same sequence of {@link ExecutionBranch} targets.
 */
public final class WorkloadClient {

    private static final List<String> FALLBACK_CATEGORIES = List.of(
            "ELECTRONICS", "APPAREL", "HOME", "GAMING", "BEAUTY"
    );
    private static final List<ProductSort> PRODUCT_SORTS = List.of(
            ProductSort.POPULARITY, ProductSort.PRICE_ASC, ProductSort.PRICE_DESC
    );

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Duration requestTimeout;

    public WorkloadClient() {
        this(Duration.ofSeconds(15));
    }

    public WorkloadClient(Duration requestTimeout) {
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout must not be null");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        this.objectMapper = ContractJson.mapper();
    }

    /**
     * Generates a deterministic sequence of {@code count} branches weighted by
     * {@link BranchDistributionSpec#orderedScenarios()}.
     */
    public static List<ExecutionBranch> sampleBranchPlan(int count, long seed) {
        if (count <= 0) {
            throw new IllegalArgumentException("count must be >= 1, got: " + count);
        }
        List<BranchDistributionSpec.ScenarioSpec> scenarios = BranchDistributionSpec.orderedScenarios();
        int totalWeight = scenarios.stream()
                .mapToInt(BranchDistributionSpec.ScenarioSpec::frequencyWeight)
                .sum();

        Random rng = new Random(seed);
        List<ExecutionBranch> plan = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int ticket = rng.nextInt(totalWeight);
            int cumulative = 0;
            ExecutionBranch picked = scenarios.getLast().branch();
            for (BranchDistributionSpec.ScenarioSpec spec : scenarios) {
                cumulative += spec.frequencyWeight();
                if (ticket < cumulative) {
                    picked = spec.branch();
                    break;
                }
            }
            plan.add(picked);
        }
        return Collections.unmodifiableList(plan);
    }

    /**
     * Executes {@code requestCount} sequential HTTP requests sampled from {@link BranchDistributionSpec}
     * against {@code baseUri} and returns high-resolution latency telemetry.
     */
    public WorkloadRunTelemetry executeWorkload(
            URI baseUri,
            String runLabel,
            int requestCount,
            long seed
    ) {
        Objects.requireNonNull(baseUri, "baseUri must not be null");
        Objects.requireNonNull(runLabel, "runLabel must not be null");
        if (requestCount <= 0) {
            throw new IllegalArgumentException("requestCount must be >= 1, got: " + requestCount);
        }

        List<ExecutionBranch> branchPlan = sampleBranchPlan(requestCount, seed);
        Random payloadRng = new Random(seed ^ 0x9E3779B97F4A7C15L);
        ServerCatalogSnapshot snapshot = discoverCatalogSnapshot(baseUri);

        List<RequestSample> samples = new ArrayList<>(requestCount);
        long workloadStartNanos = System.nanoTime();

        for (int idx = 0; idx < requestCount; idx++) {
            int sequenceIndex = idx + 1;
            ExecutionBranch targetBranch = branchPlan.get(idx);
            RequestSample sample = executeScenarioStep(
                    baseUri,
                    runLabel,
                    sequenceIndex,
                    targetBranch,
                    payloadRng,
                    snapshot
            );
            samples.add(sample);
        }

        long workloadElapsedNanos = Math.max(1L, System.nanoTime() - workloadStartNanos);
        return new WorkloadRunTelemetry(branchPlan, Collections.unmodifiableList(samples), workloadElapsedNanos);
    }

    private RequestSample executeScenarioStep(
            URI baseUri,
            String runLabel,
            int sequenceIndex,
            ExecutionBranch targetBranch,
            Random rng,
            ServerCatalogSnapshot snapshot
    ) {
        // Ensure pre-requisite state exists when ORDER_FOUND or ORDER_IDEMPOTENT_REPLAY is sampled first
        if (targetBranch == ExecutionBranch.ORDER_FOUND && snapshot.knownOrderIds.isEmpty()) {
            seedOrderForReplayAndLookup(baseUri, sequenceIndex, snapshot);
        } else if (targetBranch == ExecutionBranch.ORDER_IDEMPOTENT_REPLAY && snapshot.lastReplayOrder == null) {
            seedOrderForReplayAndLookup(baseUri, sequenceIndex, snapshot);
        }

        PreparedCall call = buildHttpRequest(baseUri, sequenceIndex, targetBranch, rng, snapshot);
        long t0 = System.nanoTime();
        HttpResponse<String> response = sendUnchecked(call.request());
        long elapsedNanos = Math.max(0L, System.nanoTime() - t0);

        Optional<String> branchHeader = response.headers().firstValue(ApiHeaders.EXECUTION_BRANCH);
        ExecutionBranch observedBranch = parseObservedBranch(branchHeader.orElse(null), targetBranch);

        captureResponseState(targetBranch, call, response, snapshot);

        return RequestSample.ofNanos(
                runLabel,
                sequenceIndex,
                call.method(),
                call.endpointPath(),
                targetBranch,
                observedBranch,
                response.statusCode(),
                elapsedNanos
        );
    }

    private PreparedCall buildHttpRequest(
            URI baseUri,
            int sequenceIndex,
            ExecutionBranch branch,
            Random rng,
            ServerCatalogSnapshot snapshot
    ) {
        return switch (branch) {
            case CATALOG_FAST_HOT_LIST -> getCall(baseUri, ApiHeaders.PRODUCTS_PATH, branch);

            case CATALOG_FILTERED_SORTED -> {
                String category = pick(snapshot.categories, rng, "ELECTRONICS");
                ProductSort sort = PRODUCT_SORTS.get(rng.nextInt(PRODUCT_SORTS.size()));
                int minPrice = 5 + rng.nextInt(25);
                int maxPrice = 250 + rng.nextInt(750);
                String queryPath = ApiHeaders.PRODUCTS_PATH
                        + "?category=" + urlEncode(category)
                        + "&minPrice=" + minPrice
                        + "&maxPrice=" + maxPrice
                        + "&sort=" + sort.name();
                yield getCall(baseUri, queryPath, branch);
            }

            case PRODUCT_DETAIL_ACTIVE -> {
                String sku = pick(snapshot.activeSkus, rng, "SKU-0001");
                yield getCall(baseUri, "/api/products/" + urlEncode(sku), branch);
            }

            case PRODUCT_DETAIL_DISCONTINUED -> {
                String sku = pick(snapshot.discontinuedSkus, rng, "SKU-DISC-01");
                yield getCall(baseUri, "/api/products/" + urlEncode(sku), branch);
            }

            case PRODUCT_NOT_FOUND -> {
                String missingSku = "SKU-MISSING-" + (9_000 + sequenceIndex);
                yield getCall(baseUri, "/api/products/" + missingSku, branch);
            }

            case QUOTE_STANDARD -> {
                String sku = pick(snapshot.highStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-0001"));
                QuoteRequest payload = new QuoteRequest(
                        "cust-std-" + (sequenceIndex % 50),
                        CustomerTier.STANDARD,
                        null,
                        List.of(new QuoteLineItemRequest(sku, 1 + rng.nextInt(2)))
                );
                yield postJsonCall(baseUri, ApiHeaders.PRICING_QUOTE_PATH, payload, null, null, branch);
            }

            case QUOTE_VIP_TIER -> {
                String sku = pick(snapshot.highStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-0002"));
                CustomerTier tier = rng.nextBoolean() ? CustomerTier.VIP : CustomerTier.PLATINUM;
                QuoteRequest payload = new QuoteRequest(
                        "cust-vip-" + (sequenceIndex % 25),
                        tier,
                        null,
                        List.of(new QuoteLineItemRequest(sku, 1 + rng.nextInt(2)))
                );
                yield postJsonCall(baseUri, ApiHeaders.PRICING_QUOTE_PATH, payload, null, null, branch);
            }

            case QUOTE_PROMO_APPLIED -> {
                String sku1 = pick(snapshot.expensiveActiveSkus, rng, pick(snapshot.activeSkus, rng, "SKU-0001"));
                String promo = rng.nextBoolean() ? "FLASH10" : "SUMMER20";
                QuoteRequest payload = new QuoteRequest(
                        "cust-promo-" + (sequenceIndex % 30),
                        CustomerTier.STANDARD,
                        promo,
                        List.of(new QuoteLineItemRequest(sku1, 3))
                );
                yield postJsonCall(baseUri, ApiHeaders.PRICING_QUOTE_PATH, payload, null, null, branch);
            }

            case QUOTE_BULK_DISCOUNT -> {
                String sku = pick(snapshot.highStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-0003"));
                int qty = 5 + rng.nextInt(4);
                QuoteRequest payload = new QuoteRequest(
                        "cust-bulk-" + (sequenceIndex % 20),
                        CustomerTier.STANDARD,
                        null,
                        List.of(new QuoteLineItemRequest(sku, qty))
                );
                yield postJsonCall(baseUri, ApiHeaders.PRICING_QUOTE_PATH, payload, null, null, branch);
            }

            case QUOTE_PROMO_REJECTED -> {
                String sku = pick(snapshot.activeSkus, rng, "SKU-0001");
                QuoteRequest payload = new QuoteRequest(
                        "cust-expired-" + sequenceIndex,
                        CustomerTier.STANDARD,
                        "EXPIRED99",
                        List.of(new QuoteLineItemRequest(sku, 1))
                );
                yield postJsonCall(baseUri, ApiHeaders.PRICING_QUOTE_PATH, payload, null, null, branch);
            }

            case INVENTORY_IN_STOCK -> {
                String sku = pick(snapshot.highStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-0001"));
                yield getCall(baseUri, "/api/inventory/" + urlEncode(sku), branch);
            }

            case INVENTORY_LOW_STOCK_ALERT -> {
                String sku = pick(snapshot.lowStockSkus, rng, "SKU-LOW-01");
                yield getCall(baseUri, "/api/inventory/" + urlEncode(sku), branch);
            }

            case RESERVE_FULL -> {
                String sku = pick(snapshot.highStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-0001"));
                InventoryReserveRequest payload = new InventoryReserveRequest(
                        sku,
                        1,
                        false,
                        "cust-res-" + sequenceIndex
                );
                yield postJsonCall(baseUri, ApiHeaders.INVENTORY_RESERVE_PATH, payload, null, null, branch);
            }

            case RESERVE_PARTIAL_ALLOWED -> {
                String sku = pick(snapshot.partialStockSkus, rng,
                        pick(snapshot.lowStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-LOW-01")));
                InventoryReserveRequest payload = new InventoryReserveRequest(
                        sku,
                        500,
                        true,
                        "cust-partial-" + sequenceIndex
                );
                yield postJsonCall(baseUri, ApiHeaders.INVENTORY_RESERVE_PATH, payload, null, null, branch);
            }

            case RESERVE_OUT_OF_STOCK -> {
                String sku = pick(snapshot.zeroOrLowStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-OOS-01"));
                InventoryReserveRequest payload = new InventoryReserveRequest(
                        sku,
                        50_000,
                        false,
                        "cust-oos-" + sequenceIndex
                );
                yield postJsonCall(baseUri, ApiHeaders.INVENTORY_RESERVE_PATH, payload, null, null, branch);
            }

            case ORDER_CREATED_STANDARD -> {
                String sku = pick(snapshot.highStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-0001"));
                String idemKey = "bench-std-" + sequenceIndex;
                OrderCreateRequest payload = new OrderCreateRequest(
                        "cust-ord-" + (sequenceIndex % 40),
                        CustomerTier.STANDARD,
                        null,
                        "tok_valid_" + sequenceIndex,
                        false,
                        List.of(new OrderItemRequest(sku, 1))
                );
                yield postJsonCall(baseUri, ApiHeaders.ORDERS_PATH, payload, idemKey, payload, branch);
            }

            case ORDER_CREATED_EXPEDITED_VIP -> {
                String sku = pick(snapshot.highStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-0002"));
                String idemKey = "bench-vip-" + sequenceIndex;
                CustomerTier tier = rng.nextBoolean() ? CustomerTier.VIP : CustomerTier.PLATINUM;
                OrderCreateRequest payload = new OrderCreateRequest(
                        "cust-vip-ord-" + (sequenceIndex % 20),
                        tier,
                        null,
                        "tok_vip_" + sequenceIndex,
                        true,
                        List.of(new OrderItemRequest(sku, 1))
                );
                yield postJsonCall(baseUri, ApiHeaders.ORDERS_PATH, payload, idemKey, payload, branch);
            }

            case ORDER_IDEMPOTENT_REPLAY -> {
                ReplayOrderSeed replay = snapshot.lastReplayOrder;
                String idemKey = replay != null ? replay.idempotencyKey() : "bench-replay-fallback";
                OrderCreateRequest payload = replay != null
                        ? replay.request()
                        : new OrderCreateRequest(
                                "cust-replay-0",
                                CustomerTier.STANDARD,
                                null,
                                "tok_replay_0",
                                false,
                                List.of(new OrderItemRequest(pick(snapshot.activeSkus, rng, "SKU-0001"), 1))
                        );
                yield postJsonCall(baseUri, ApiHeaders.ORDERS_PATH, payload, idemKey, null, branch);
            }

            case ORDER_REJECTED_INSUFFICIENT_STOCK -> {
                String sku = pick(snapshot.zeroOrLowStockSkus, rng, pick(snapshot.activeSkus, rng, "SKU-OOS-01"));
                String idemKey = "bench-nostock-" + sequenceIndex;
                OrderCreateRequest payload = new OrderCreateRequest(
                        "cust-nostock-" + sequenceIndex,
                        CustomerTier.STANDARD,
                        null,
                        "tok_valid_" + sequenceIndex,
                        false,
                        List.of(new OrderItemRequest(sku, 50_000))
                );
                yield postJsonCall(baseUri, ApiHeaders.ORDERS_PATH, payload, idemKey, null, branch);
            }

            case ORDER_VALIDATION_ERROR -> {
                String idemKey = "bench-invalid-" + sequenceIndex;
                OrderCreateRequest payload = new OrderCreateRequest(
                        "",
                        CustomerTier.STANDARD,
                        null,
                        "",
                        false,
                        List.of()
                );
                yield postJsonCall(baseUri, ApiHeaders.ORDERS_PATH, payload, idemKey, null, branch);
            }

            case ORDER_FOUND -> {
                String orderId = pick(snapshot.knownOrderIds, rng, "ORD-SEED-0001");
                yield getCall(baseUri, "/api/orders/" + urlEncode(orderId), branch);
            }

            case ORDER_NOT_FOUND -> {
                String missingOrderId = "ORD-MISSING-" + (90_000 + sequenceIndex);
                yield getCall(baseUri, "/api/orders/" + missingOrderId, branch);
            }
        };
    }

    /**
     * Performs lightweight pre-workload catalog inspection so generated requests use genuine seeded SKUs
     * when running against the full Spring Boot store application, while gracefully falling back to defaults
     * when running against minimal test HTTP stubs.
     */
    private ServerCatalogSnapshot discoverCatalogSnapshot(URI baseUri) {
        ServerCatalogSnapshot snapshot = new ServerCatalogSnapshot();
        try {
            HttpRequest hotReq = HttpRequest.newBuilder(baseUri.resolve(ApiHeaders.PRODUCTS_PATH))
                    .timeout(requestTimeout)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(hotReq, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200 && resp.body() != null && resp.body().trim().startsWith("{")) {
                CatalogPageResponse page = objectMapper.readValue(resp.body(), CatalogPageResponse.class);
                ingestProducts(page.items(), snapshot);
            }

            // Also inspect a broader price query to discover low-stock / discontinued SKUs if exposed
            HttpRequest broadReq = HttpRequest.newBuilder(
                            baseUri.resolve(ApiHeaders.PRODUCTS_PATH + "?minPrice=0&maxPrice=99999&sort=POPULARITY"))
                    .timeout(requestTimeout)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> broadResp = httpClient.send(broadReq, HttpResponse.BodyHandlers.ofString());
            if (broadResp.statusCode() == 200 && broadResp.body() != null && broadResp.body().trim().startsWith("{")) {
                CatalogPageResponse page = objectMapper.readValue(broadResp.body(), CatalogPageResponse.class);
                ingestProducts(page.items(), snapshot);
            }
        } catch (Exception ignored) {
            // Stub servers may return minimal payloads; fallback SKU lists remain active.
        }
        snapshot.ensureNonEmptyDefaults();
        return snapshot;
    }

    private void ingestProducts(List<ProductSummaryResponse> items, ServerCatalogSnapshot snapshot) {
        if (items == null) {
            return;
        }
        for (ProductSummaryResponse item : items) {
            if (item == null || item.sku() == null || item.sku().isBlank()) {
                continue;
            }
            if (item.category() != null && !item.category().isBlank()) {
                snapshot.categoriesSet.add(item.category());
            }
            if (item.status() == ProductStatus.DISCONTINUED) {
                snapshot.discontinuedSkuSet.add(item.sku());
            } else {
                snapshot.activeSkuSet.add(item.sku());
                if (item.availableStock() >= 40) {
                    snapshot.highStockSkuSet.add(item.sku());
                } else if (item.availableStock() > 0 && item.availableStock() <= 10) {
                    snapshot.lowStockSkuSet.add(item.sku());
                    snapshot.partialStockSkuSet.add(item.sku());
                    snapshot.zeroOrLowStockSkuSet.add(item.sku());
                } else if (item.availableStock() == 0) {
                    snapshot.zeroOrLowStockSkuSet.add(item.sku());
                }
                if (item.unitPrice() != null && item.unitPrice().doubleValue() >= 45.0 && item.availableStock() >= 10) {
                    snapshot.expensiveActiveSkuSet.add(item.sku());
                }
            }
        }
    }

    private void seedOrderForReplayAndLookup(URI baseUri, int sequenceIndex, ServerCatalogSnapshot snapshot) {
        try {
            String sku = snapshot.highStockSkus.isEmpty() ? snapshot.activeSkus.getFirst() : snapshot.highStockSkus.getFirst();
            String idemKey = "bench-seed-order-" + sequenceIndex;
            OrderCreateRequest reqPayload = new OrderCreateRequest(
                    "cust-seed-0",
                    CustomerTier.STANDARD,
                    null,
                    "tok_seed_0",
                    false,
                    List.of(new OrderItemRequest(sku, 1))
            );
            PreparedCall seedCall = postJsonCall(
                    baseUri,
                    ApiHeaders.ORDERS_PATH,
                    reqPayload,
                    idemKey,
                    reqPayload,
                    ExecutionBranch.ORDER_CREATED_STANDARD
            );
            HttpResponse<String> resp = sendUnchecked(seedCall.request());
            captureResponseState(ExecutionBranch.ORDER_CREATED_STANDARD, seedCall, resp, snapshot);
            if (snapshot.lastReplayOrder == null) {
                snapshot.lastReplayOrder = new ReplayOrderSeed(idemKey, reqPayload);
            }
        } catch (Exception ignored) {
            // Best-effort seed; subsequent step will still execute cleanly
        }
    }

    private void captureResponseState(
            ExecutionBranch targetBranch,
            PreparedCall call,
            HttpResponse<String> response,
            ServerCatalogSnapshot snapshot
    ) {
        if (response.body() == null || response.body().isBlank()) {
            return;
        }
        String trimmed = response.body().trim();
        if (!trimmed.startsWith("{")) {
            return;
        }
        try {
            if ((targetBranch == ExecutionBranch.ORDER_CREATED_STANDARD
                    || targetBranch == ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP)
                    && response.statusCode() >= 200 && response.statusCode() < 300) {
                OrderResponse order = objectMapper.readValue(trimmed, OrderResponse.class);
                if (order.orderId() != null && !order.orderId().isBlank()
                        && !snapshot.knownOrderIds.contains(order.orderId())) {
                    snapshot.knownOrderIds.add(order.orderId());
                }
                if (call.idempotencyKey() != null && call.orderRequestForReplay() != null) {
                    snapshot.lastReplayOrder = new ReplayOrderSeed(call.idempotencyKey(), call.orderRequestForReplay());
                }
            } else if (targetBranch == ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED && response.statusCode() == 200) {
                ProductDetailResponse detail = objectMapper.readValue(trimmed, ProductDetailResponse.class);
                for (String rep : detail.replacementSkus()) {
                    if (rep != null && !rep.isBlank() && !snapshot.activeSkus.contains(rep)) {
                        snapshot.activeSkus.add(rep);
                    }
                }
            }
        } catch (Exception ignored) {
            // Non-OrderResponse stub JSON is tolerated gracefully
        }
    }

    private PreparedCall getCall(URI baseUri, String endpointPath, ExecutionBranch targetBranch) {
        HttpRequest req = HttpRequest.newBuilder(baseUri.resolve(endpointPath))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header("X-Benchmark-Target-Branch", targetBranch.name())
                .GET()
                .build();
        return new PreparedCall("GET", endpointPath, req, null, null);
    }

    private PreparedCall postJsonCall(
            URI baseUri,
            String endpointPath,
            Object bodyPayload,
            String idempotencyKey,
            OrderCreateRequest orderRequestForReplay,
            ExecutionBranch targetBranch
    ) {
        try {
            String json = objectMapper.writeValueAsString(bodyPayload);
            HttpRequest.Builder builder = HttpRequest.newBuilder(baseUri.resolve(endpointPath))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("X-Benchmark-Target-Branch", targetBranch.name())
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                builder.header(ApiHeaders.IDEMPOTENCY_KEY, idempotencyKey);
            }
            return new PreparedCall("POST", endpointPath, builder.build(), idempotencyKey, orderRequestForReplay);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize request payload for " + endpointPath, e);
        }
    }

    private HttpResponse<String> sendUnchecked(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending benchmark request to " + request.uri(), e);
        } catch (IOException e) {
            throw new IllegalStateException("HTTP request failed during benchmark: " + request.uri(), e);
        }
    }

    private static ExecutionBranch parseObservedBranch(String headerValue, ExecutionBranch fallback) {
        if (headerValue == null || headerValue.isBlank()) {
            return fallback;
        }
        try {
            return ExecutionBranch.fromHeaderValue(headerValue);
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    private static <T> T pick(List<T> candidates, Random rng, T fallback) {
        if (candidates == null || candidates.isEmpty()) {
            return fallback;
        }
        return candidates.get(rng.nextInt(candidates.size()));
    }

    private static String urlEncode(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }

    private record PreparedCall(
            String method,
            String endpointPath,
            HttpRequest request,
            String idempotencyKey,
            OrderCreateRequest orderRequestForReplay
    ) {
    }

    private record ReplayOrderSeed(String idempotencyKey, OrderCreateRequest request) {
    }

    /**
     * Output of a deterministic {@link WorkloadClient#executeWorkload} invocation.
     */
    public record WorkloadRunTelemetry(
            List<ExecutionBranch> branchPlan,
            List<RequestSample> samples,
            long workloadElapsedNanos
    ) {
    }

    private static final class ServerCatalogSnapshot {
        final Set<String> categoriesSet = new LinkedHashSet<>();
        final Set<String> activeSkuSet = new LinkedHashSet<>();
        final Set<String> discontinuedSkuSet = new LinkedHashSet<>();
        final Set<String> highStockSkuSet = new LinkedHashSet<>();
        final Set<String> lowStockSkuSet = new LinkedHashSet<>();
        final Set<String> partialStockSkuSet = new LinkedHashSet<>();
        final Set<String> zeroOrLowStockSkuSet = new LinkedHashSet<>();
        final Set<String> expensiveActiveSkuSet = new LinkedHashSet<>();

        List<String> categories = new ArrayList<>();
        List<String> activeSkus = new ArrayList<>();
        List<String> discontinuedSkus = new ArrayList<>();
        List<String> highStockSkus = new ArrayList<>();
        List<String> lowStockSkus = new ArrayList<>();
        List<String> partialStockSkus = new ArrayList<>();
        List<String> zeroOrLowStockSkus = new ArrayList<>();
        List<String> expensiveActiveSkus = new ArrayList<>();
        final List<String> knownOrderIds = new ArrayList<>();
        ReplayOrderSeed lastReplayOrder;

        void ensureNonEmptyDefaults() {
            categories = categoriesSet.isEmpty()
                    ? new ArrayList<>(FALLBACK_CATEGORIES)
                    : new ArrayList<>(categoriesSet);
            activeSkus = activeSkuSet.isEmpty()
                    ? new ArrayList<>(List.of("SKU-0001", "SKU-0002", "SKU-0003", "SKU-0004", "SKU-0005"))
                    : new ArrayList<>(activeSkuSet);
            discontinuedSkus = discontinuedSkuSet.isEmpty()
                    ? new ArrayList<>(List.of("SKU-DISC-01", "SKU-DISC-02", "SKU-0245"))
                    : new ArrayList<>(discontinuedSkuSet);
            highStockSkus = highStockSkuSet.isEmpty()
                    ? new ArrayList<>(activeSkus)
                    : new ArrayList<>(highStockSkuSet);
            lowStockSkus = lowStockSkuSet.isEmpty()
                    ? new ArrayList<>(List.of("SKU-LOW-01", "SKU-0230"))
                    : new ArrayList<>(lowStockSkuSet);
            partialStockSkus = partialStockSkuSet.isEmpty()
                    ? new ArrayList<>(lowStockSkus)
                    : new ArrayList<>(partialStockSkuSet);
            zeroOrLowStockSkus = zeroOrLowStockSkuSet.isEmpty()
                    ? new ArrayList<>(List.of("SKU-OOS-01", "SKU-LOW-01"))
                    : new ArrayList<>(zeroOrLowStockSkuSet);
            expensiveActiveSkus = expensiveActiveSkuSet.isEmpty()
                    ? new ArrayList<>(highStockSkus)
                    : new ArrayList<>(expensiveActiveSkuSet);
        }
    }
}
