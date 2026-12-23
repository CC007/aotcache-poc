package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiPaths.HEALTH;
import static com.example.aotcache.contract.ApiPaths.PRODUCTS;
import static com.example.aotcache.contract.ApiPaths.productBySku;
import static com.example.aotcache.contract.ExecutionBranch.CATALOG_FAST_HOT_LIST;
import static com.example.aotcache.contract.ExecutionBranch.CATALOG_FILTERED_SORTED;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_DETAIL_ACTIVE;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.contract.ProductSort.POPULARITY;
import static com.example.aotcache.contract.ProductSort.PRICE_ASC;
import static com.example.aotcache.store.domain.ProductStatus.ACTIVE;
import static com.example.aotcache.store.domain.ProductStatus.DISCONTINUED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.ProductRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.datasource.url=jdbc:h2:mem:catalog_health_it;DB_CLOSE_DELAY=-1",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CatalogAndHealthControllerIntegrationTest {

    private static final int FEATURED_PRODUCT_COUNT = 25;
    private static final int ACTIVE_PRODUCT_COUNT = 40;
    private static final String SEED_ACTIVE_SKU = "SKU-HOT-001";
    private static final String SEED_SECONDARY_ACTIVE_SKU = "SKU-HOT-002";
    private static final String SEED_DISCONTINUED_SKU = "SKU-DISC-001";
    private static final String SEED_MISSING_SKU = "SKU-MISSING-999";
    private static final Instant SEED_TIMESTAMP = Instant.parse("2026-01-15T12:00:00Z");
    private static final List<String> CATEGORIES = List.of(
            "ELECTRONICS", "HOME_OFFICE", "APPAREL", "GAMING");

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @BeforeAll
    void seedCatalogFixtures() {
        inventoryRepository.deleteAllInBatch();
        productRepository.deleteAllInBatch();

        var products = new ArrayList<ProductEntity>(ACTIVE_PRODUCT_COUNT + 2);
        var inventoryItems = new ArrayList<InventoryItemEntity>(ACTIVE_PRODUCT_COUNT + 2);

        for (var idx = 1; idx <= ACTIVE_PRODUCT_COUNT; idx++) {
            var sku = switch (idx) {
                case 1 -> SEED_ACTIVE_SKU;
                case 2 -> SEED_SECONDARY_ACTIVE_SKU;
                default -> String.format("SKU-%04d", idx);
            };
            var category = idx <= 2 ? "ELECTRONICS" : CATEGORIES.get((idx - 1) % CATEGORIES.size());
            var featured = idx <= FEATURED_PRODUCT_COUNT;
            var popularityScore = featured ? 1_000 - (idx * 10) : 650 - (idx * 3);
            var unitPrice = switch (idx) {
                case 1 -> new BigDecimal("79.99");
                case 2 -> new BigDecimal("129.99");
                default -> BigDecimal.valueOf(1_999L + (idx * 1_150L), 2);
            };

            products.add(new ProductEntity(
                    deterministicUuid("product:" + sku),
                    sku,
                    "Catalog Test Item #" + idx,
                    category,
                    "Deterministic catalog test product " + sku,
                    unitPrice,
                    new BigDecimal("0.750"),
                    popularityScore,
                    featured,
                    ACTIVE,
                    List.of(),
                    SEED_TIMESTAMP.plusSeconds(idx * 60L)));

            inventoryItems.add(new InventoryItemEntity(
                    deterministicUuid("inventory:" + sku),
                    sku,
                    120 + (idx * 5),
                    idx % 4,
                    20,
                    "WH-EAST",
                    SEED_TIMESTAMP.plusSeconds(idx * 60L + 300L)));
        }

        products.add(new ProductEntity(
                deterministicUuid("product:" + SEED_DISCONTINUED_SKU),
                SEED_DISCONTINUED_SKU,
                "Discontinued Catalog Headphones",
                "ELECTRONICS",
                "Discontinued model succeeded by active hot SKUs",
                new BigDecimal("199.99"),
                new BigDecimal("0.420"),
                300,
                false,
                DISCONTINUED,
                List.of(SEED_ACTIVE_SKU, SEED_SECONDARY_ACTIVE_SKU),
                SEED_TIMESTAMP.plusSeconds(3_600L)));
        inventoryItems.add(new InventoryItemEntity(
                deterministicUuid("inventory:" + SEED_DISCONTINUED_SKU),
                SEED_DISCONTINUED_SKU,
                0,
                0,
                5,
                "WH-EAST",
                SEED_TIMESTAMP.plusSeconds(3_900L)));

        productRepository.saveAllAndFlush(products);
        inventoryRepository.saveAllAndFlush(inventoryItems);
    }

    private static String deterministicUuid(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }

    @Test
    void getApiHealthReturns200WithStartupEpochNanosDatabaseMetadataAndAotArguments() throws Exception {
        var response = restTemplate.getForEntity(HEALTH, HealthMetadataResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo("UP");
        assertThat(body.startupEpochMillis()).isPositive();
        assertThat(body.startupNanoTime()).isPositive();
        assertThat(body.readyEpochMillis()).isGreaterThanOrEqualTo(body.startupEpochMillis());
        assertThat(body.javaVersion()).startsWith("27");
        assertThat(body.databaseDriver()).isEqualTo("org.h2.Driver");
        assertThat(body.databaseUrl()).startsWith("jdbc:h2:mem:catalog_health_it");
        assertThat(body.jvmAotArguments()).isNotNull();

        mockMvc.perform(get(HEALTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.databaseDriver").value("org.h2.Driver"))
                .andExpect(jsonPath("$.startupEpochMillis").isNumber())
                .andExpect(jsonPath("$.startupNanoTime").isNumber())
                .andExpect(jsonPath("$.readyEpochMillis").isNumber())
                .andExpect(jsonPath("$.jvmAotArguments").isArray());
    }

    @Test
    void getProductsWithoutFilterEmitsCatalogFastHotListBranch() throws Exception {
        var response = restTemplate.getForEntity(PRODUCTS, CatalogPageResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(CATALOG_FAST_HOT_LIST.headerValue());

        var page = response.getBody();
        assertThat(page).isNotNull();
        assertThat(page.hotList()).isTrue();
        assertThat(page.totalElements()).isEqualTo(FEATURED_PRODUCT_COUNT);
        assertThat(page.items()).hasSize(FEATURED_PRODUCT_COUNT);
        assertThat(page.categoryFilter()).isNull();
        assertThat(page.minPrice()).isNull();
        assertThat(page.maxPrice()).isNull();
        assertThat(page.sort()).isEqualTo(POPULARITY);
        assertThat(page.items()).allSatisfy(item -> {
            assertThat(item.featured()).isTrue();
            assertThat(item.status()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(item.availableStock()).isPositive();
            assertThat(item.popularityScore()).isGreaterThanOrEqualTo(750);
        });
        assertThat(page.items())
                .isSortedAccordingTo(Comparator.comparingInt(ProductSummaryResponse::popularityScore).reversed()
                        .thenComparing(ProductSummaryResponse::sku));

        mockMvc.perform(get(PRODUCTS)
                        .param("featuredOnly", "true")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, CATALOG_FAST_HOT_LIST.headerValue()))
                .andExpect(jsonPath("$.hotList").value(true))
                .andExpect(jsonPath("$.totalElements").value(FEATURED_PRODUCT_COUNT))
                .andExpect(jsonPath("$.items.length()").value(20));
    }

    @Test
    void getProductsWithExplicitDefaultPopularitySortEmitsCatalogFastHotListBranch() {
        var explicitPopularityResponse = restTemplate.getForEntity(
                PRODUCTS + "?sort=POPULARITY",
                CatalogPageResponse.class);

        assertThat(explicitPopularityResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(explicitPopularityResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(CATALOG_FAST_HOT_LIST.headerValue());
        assertThat(explicitPopularityResponse.getBody()).isNotNull();
        assertThat(explicitPopularityResponse.getBody().hotList()).isTrue();
        assertThat(explicitPopularityResponse.getBody().sort()).isEqualTo(POPULARITY);
        assertThat(explicitPopularityResponse.getBody().items()).hasSize(FEATURED_PRODUCT_COUNT);
    }

    @Test
    void getProductsWithCategoryPriceRangeAndSortEmitsCatalogFilteredSortedBranch() throws Exception {
        var url = PRODUCTS + "?category=electronics&minPrice=25.00&maxPrice=350.00&sort=PRICE_ASC";
        var ascResponse = restTemplate.getForEntity(url, CatalogPageResponse.class);

        assertThat(ascResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ascResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(CATALOG_FILTERED_SORTED.headerValue());

        var ascPage = ascResponse.getBody();
        assertThat(ascPage).isNotNull();
        assertThat(ascPage.hotList()).isFalse();
        assertThat(ascPage.categoryFilter()).isEqualTo("ELECTRONICS");
        assertThat(ascPage.minPrice()).isEqualByComparingTo("25.00");
        assertThat(ascPage.maxPrice()).isEqualByComparingTo("350.00");
        assertThat(ascPage.sort()).isEqualTo(PRICE_ASC);
        assertThat(ascPage.items()).isNotEmpty();
        assertThat(ascPage.totalElements()).isEqualTo(ascPage.items().size());
        assertThat(ascPage.items()).allSatisfy(item -> {
            assertThat(item.category()).isEqualTo("ELECTRONICS");
            assertThat(item.status()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(item.unitPrice()).isBetween(new BigDecimal("25.00"), new BigDecimal("350.00"));
        });
        assertThat(ascPage.items())
                .isSortedAccordingTo(Comparator.comparing(ProductSummaryResponse::unitPrice)
                        .thenComparing(ProductSummaryResponse::sku));

        mockMvc.perform(get(PRODUCTS)
                        .param("category", "ELECTRONICS")
                        .param("minPrice", "25.00")
                        .param("maxPrice", "500.00")
                        .param("sort", "PRICE_ASC")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, CATALOG_FILTERED_SORTED.headerValue()))
                .andExpect(jsonPath("$.hotList").value(false))
                .andExpect(jsonPath("$.categoryFilter").value("ELECTRONICS"));
    }

    @Test
    void getProductsWithPriceDescSortEmitsCatalogFilteredSortedBranch() {
        var descResponse = restTemplate.getForEntity(PRODUCTS + "?sort=PRICE_DESC", CatalogPageResponse.class);

        assertThat(descResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(descResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(CATALOG_FILTERED_SORTED.headerValue());
        assertThat(descResponse.getBody()).isNotNull();
        assertThat(descResponse.getBody().hotList()).isFalse();
        assertThat(descResponse.getBody().items()).hasSize(ACTIVE_PRODUCT_COUNT);
        assertThat(descResponse.getBody().items())
                .isSortedAccordingTo(Comparator.comparing(ProductSummaryResponse::unitPrice).reversed()
                        .thenComparing(ProductSummaryResponse::sku));
    }

    @Test
    void getProductsWithFeaturedOnlyFalseEmitsCatalogFilteredSortedBranch() {
        var featuredFalseResponse = restTemplate.getForEntity(
                PRODUCTS + "?featuredOnly=false&page=0&size=15",
                CatalogPageResponse.class);

        assertThat(featuredFalseResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(featuredFalseResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(CATALOG_FILTERED_SORTED.headerValue());
        assertThat(featuredFalseResponse.getBody()).isNotNull();
        assertThat(featuredFalseResponse.getBody().items()).hasSize(15);
        assertThat(featuredFalseResponse.getBody().totalElements()).isEqualTo(ACTIVE_PRODUCT_COUNT);
    }

    @Test
    void featuredOnlyWithFiltersReturnsOnlyMatchingFeaturedProducts() {
        var response = restTemplate.getForEntity(
                PRODUCTS + "?featuredOnly=true&category=electronics&minPrice=25.00&maxPrice=350.00&sort=PRICE_ASC",
                CatalogPageResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(CATALOG_FILTERED_SORTED.headerValue());
        var body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.hotList()).isFalse();
        assertThat(body.totalElements()).isEqualTo(8);
        assertThat(body.items()).hasSize(8).allSatisfy(item -> {
            assertThat(item.featured()).isTrue();
            assertThat(item.category()).isEqualTo("ELECTRONICS");
            assertThat(item.unitPrice()).isBetween(new BigDecimal("25.00"), new BigDecimal("350.00"));
        });
        assertThat(body.items()).isSortedAccordingTo(Comparator.comparing(ProductSummaryResponse::unitPrice)
                .thenComparing(ProductSummaryResponse::sku));
    }

    @Test
    void featuredOnlySortedPaginationCountsAllMatchesBeforeSlicing() {
        var response = restTemplate.getForEntity(
                PRODUCTS + "?featuredOnly=true&sort=PRICE_ASC&page=1&size=3",
                CatalogPageResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(CATALOG_FILTERED_SORTED.headerValue());
        var body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.totalElements()).isEqualTo(FEATURED_PRODUCT_COUNT);
        assertThat(body.items()).extracting(ProductSummaryResponse::sku)
                .containsExactly("SKU-HOT-001", "SKU-0006", "SKU-0007");
        assertThat(body.items()).allSatisfy(item -> assertThat(item.featured()).isTrue());
    }

    @Test
    void getProductDetailActiveEmitsProductDetailActiveBranch() throws Exception {
        var response = restTemplate.getForEntity(
                productBySku(SEED_ACTIVE_SKU),
                ProductDetailResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(PRODUCT_DETAIL_ACTIVE.headerValue());

        var detail = response.getBody();
        assertThat(detail).isNotNull();
        assertThat(detail.sku()).isEqualTo(SEED_ACTIVE_SKU);
        assertThat(detail.status()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(detail.featured()).isTrue();
        assertThat(detail.availableStock()).isPositive();
        assertThat(detail.lowStock()).isFalse();
        assertThat(detail.replacementSkus()).isEmpty();

        mockMvc.perform(get(productBySku(SEED_ACTIVE_SKU)))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, PRODUCT_DETAIL_ACTIVE.headerValue()))
                .andExpect(jsonPath("$.sku").value(SEED_ACTIVE_SKU));
    }

    @Test
    void getProductDetailDiscontinuedEmitsProductDetailDiscontinuedBranchWithActiveReplacements() throws Exception {
        var response = restTemplate.getForEntity(
                productBySku(SEED_DISCONTINUED_SKU),
                ProductDetailResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(PRODUCT_DETAIL_DISCONTINUED.headerValue());

        var detail = response.getBody();
        assertThat(detail).isNotNull();
        assertThat(detail.sku()).isEqualTo(SEED_DISCONTINUED_SKU);
        assertThat(detail.status()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(detail.availableStock()).isZero();
        var replacementSkus = detail.replacementSkus();
        assertThat(replacementSkus).containsExactly(SEED_ACTIVE_SKU, SEED_SECONDARY_ACTIVE_SKU);

        for (var replacementSku : replacementSkus) {
            var replacementResp = restTemplate.getForEntity(
                    productBySku(replacementSku),
                    ProductDetailResponse.class);
            assertThat(replacementResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(replacementResp.getHeaders().getFirst(EXECUTION_BRANCH))
                    .isEqualTo(PRODUCT_DETAIL_ACTIVE.headerValue());
            assertThat(replacementResp.getBody()).isNotNull();
            assertThat(replacementResp.getBody().status()).isEqualTo(ProductStatus.ACTIVE);
        }

        mockMvc.perform(get(productBySku(SEED_DISCONTINUED_SKU)))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, PRODUCT_DETAIL_DISCONTINUED.headerValue()))
                .andExpect(jsonPath("$.replacementSkus").isNotEmpty());
    }

    @Test
    void getProductDetailUnknownSkuEmits404ProductNotFoundBranchAndApiErrorResponse() throws Exception {
        var missingPath = productBySku(SEED_MISSING_SKU);
        var response = restTemplate.getForEntity(missingPath, ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(PRODUCT_NOT_FOUND.headerValue());

        var error = response.getBody();
        assertThat(error).isNotNull();
        assertThat(error.status()).isEqualTo(404);
        assertThat(error.errorCode()).isEqualTo("PRODUCT_NOT_FOUND");
        assertThat(error.branch()).isEqualTo(PRODUCT_NOT_FOUND);
        assertThat(error.path()).isEqualTo(missingPath);
        assertThat(error.details()).containsEntry("sku", SEED_MISSING_SKU);
        assertThat(error.timestamp()).isNotNull();

        mockMvc.perform(get(missingPath))
                .andExpect(status().isNotFound())
                .andExpect(header().string(EXECUTION_BRANCH, PRODUCT_NOT_FOUND.headerValue()))
                .andExpect(jsonPath("$.branch").value(PRODUCT_NOT_FOUND.name()));
    }

    @Test
    void getProductsWithInvertedPriceBoundsReturns400BadRequest() {
        var priceError = restTemplate.getForEntity(
                PRODUCTS + "?minPrice=200.00&maxPrice=50.00",
                ApiErrorResponse.class);

        assertThat(priceError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(priceError.getBody()).isNotNull();
        assertThat(priceError.getBody().status()).isEqualTo(400);
        assertThat(priceError.getBody().errorCode()).isEqualTo("BAD_REQUEST");
    }

    @Test
    void getProductsWithNegativePageReturns400BadRequest() {
        var pageError = restTemplate.getForEntity(
                PRODUCTS + "?page=-1&size=20",
                ApiErrorResponse.class);

        assertThat(pageError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(pageError.getBody()).isNotNull();
        assertThat(pageError.getBody().status()).isEqualTo(400);
    }

    @Test
    void getProductsWithUnknownSortReturns400BadRequest() {
        var sortError = restTemplate.getForEntity(
                PRODUCTS + "?sort=UNKNOWN_SORT",
                ApiErrorResponse.class);

        assertThat(sortError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(sortError.getBody()).isNotNull();
        assertThat(sortError.getBody().status()).isEqualTo(400);
        assertThat(sortError.getBody().errorCode()).isEqualTo("BAD_REQUEST");
    }
}
