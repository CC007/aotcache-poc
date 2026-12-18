package com.example.aotcache.store.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.contract.ProductSort;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.contract.ProductSummaryResponse;
import com.example.aotcache.store.seed.StoreDataSeeder;
import com.example.aotcache.store.service.HealthService;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class CatalogAndHealthControllerIntegrationTest {

    @TempDir
    static Path tempDbDir;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("store.db.dir", () -> tempDbDir.toAbsolutePath().toString());
        registry.add("store.db.clean-on-startup", () -> "true");
        registry.add("store.db.seed-on-startup", () -> "true");
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private HealthService healthService;

    @Test
    void getApiHealthReturns200WithStartupEpochAndRuntimeMetadata() {
        ResponseEntity<HealthMetadataResponse> response =
                restTemplate.getForEntity(ApiHeaders.HEALTH_PATH, HealthMetadataResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        HealthMetadataResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo("UP");
        assertThat(body.startupEpochMillis()).isPositive();
        assertThat(body.startupNanoTime()).isPositive();
        assertThat(body.readyEpochMillis()).isGreaterThanOrEqualTo(body.startupEpochMillis());
        assertThat(body.javaVersion()).startsWith("27");
        assertThat(body.databaseDriver()).isEqualTo("org.h2.Driver");
        assertThat(body.databaseUrl()).startsWith("jdbc:h2:file:");
        assertThat(body.jvmAotArguments()).isNotNull();

        assertThat(healthService.getConfiguredDriverClassName()).isEqualTo("org.h2.Driver");
        assertThat(healthService.getConfiguredJdbcUrl()).startsWith("jdbc:h2:file:");
    }

    @Test
    void mockMvcVerifiesHealthAndAllFiveCatalogExecutionBranchesIncludingScenarioQueryParams() throws Exception {
        mockMvc.perform(get(ApiHeaders.HEALTH_PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.databaseDriver").value("org.h2.Driver"))
                .andExpect(jsonPath("$.startupEpochMillis").isNumber())
                .andExpect(jsonPath("$.readyEpochMillis").isNumber())
                .andExpect(jsonPath("$.jvmAotArguments").isArray());

        mockMvc.perform(get(ApiHeaders.PRODUCTS_PATH)
                        .param("featuredOnly", "true")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        ApiHeaders.EXECUTION_BRANCH,
                        ExecutionBranch.CATALOG_FAST_HOT_LIST.headerValue()))
                .andExpect(jsonPath("$.hotList").value(true))
                .andExpect(jsonPath("$.totalElements").value(StoreDataSeeder.FEATURED_PRODUCT_COUNT))
                .andExpect(jsonPath("$.items.length()").value(20));

        mockMvc.perform(get(ApiHeaders.PRODUCTS_PATH)
                        .param("category", "ELECTRONICS")
                        .param("minPrice", "25.00")
                        .param("maxPrice", "500.00")
                        .param("sort", "PRICE_ASC")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        ApiHeaders.EXECUTION_BRANCH,
                        ExecutionBranch.CATALOG_FILTERED_SORTED.headerValue()))
                .andExpect(jsonPath("$.hotList").value(false))
                .andExpect(jsonPath("$.categoryFilter").value("ELECTRONICS"));

        mockMvc.perform(get(ApiHeaders.PRODUCTS_PATH + "/" + StoreDataSeeder.SEED_ACTIVE_SKU))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        ApiHeaders.EXECUTION_BRANCH,
                        ExecutionBranch.PRODUCT_DETAIL_ACTIVE.headerValue()))
                .andExpect(jsonPath("$.sku").value(StoreDataSeeder.SEED_ACTIVE_SKU));

        mockMvc.perform(get(ApiHeaders.PRODUCTS_PATH + "/" + StoreDataSeeder.SEED_DISCONTINUED_SKU))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        ApiHeaders.EXECUTION_BRANCH,
                        ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED.headerValue()))
                .andExpect(jsonPath("$.replacementSkus").isNotEmpty());

        mockMvc.perform(get(ApiHeaders.PRODUCTS_PATH + "/SKU-MISSING-999"))
                .andExpect(status().isNotFound())
                .andExpect(header().string(
                        ApiHeaders.EXECUTION_BRANCH,
                        ExecutionBranch.PRODUCT_NOT_FOUND.headerValue()))
                .andExpect(jsonPath("$.branch").value(ExecutionBranch.PRODUCT_NOT_FOUND.name()));
    }

    @Test
    void getProductsWithoutFilterEmitsCatalogFastHotListBranch() {
        ResponseEntity<CatalogPageResponse> response =
                restTemplate.getForEntity(ApiHeaders.PRODUCTS_PATH, CatalogPageResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.CATALOG_FAST_HOT_LIST.headerValue());

        CatalogPageResponse page = response.getBody();
        assertThat(page).isNotNull();
        assertThat(page.hotList()).isTrue();
        assertThat(page.totalElements()).isEqualTo(StoreDataSeeder.FEATURED_PRODUCT_COUNT);
        assertThat(page.items()).hasSize(StoreDataSeeder.FEATURED_PRODUCT_COUNT);
        assertThat(page.categoryFilter()).isNull();
        assertThat(page.minPrice()).isNull();
        assertThat(page.maxPrice()).isNull();
        assertThat(page.sort()).isEqualTo(ProductSort.POPULARITY);
        assertThat(page.items()).allSatisfy(item -> {
            assertThat(item.featured()).isTrue();
            assertThat(item.status()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(item.availableStock()).isPositive();
            assertThat(item.popularityScore()).isGreaterThanOrEqualTo(700);
        });
        assertThat(page.items())
                .isSortedAccordingTo(Comparator.comparingInt(ProductSummaryResponse::popularityScore).reversed()
                        .thenComparing(ProductSummaryResponse::sku));
    }

    @Test
    void getProductsWithCategoryPriceRangeAndSortEmitsCatalogFilteredSortedBranch() {
        String url = ApiHeaders.PRODUCTS_PATH + "?category=electronics&minPrice=25.00&maxPrice=350.00&sort=PRICE_ASC";
        ResponseEntity<CatalogPageResponse> ascResponse =
                restTemplate.getForEntity(url, CatalogPageResponse.class);

        assertThat(ascResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ascResponse.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.CATALOG_FILTERED_SORTED.headerValue());

        CatalogPageResponse ascPage = ascResponse.getBody();
        assertThat(ascPage).isNotNull();
        assertThat(ascPage.hotList()).isFalse();
        assertThat(ascPage.categoryFilter()).isEqualTo("ELECTRONICS");
        assertThat(ascPage.minPrice()).isEqualByComparingTo("25.00");
        assertThat(ascPage.maxPrice()).isEqualByComparingTo("350.00");
        assertThat(ascPage.sort()).isEqualTo(ProductSort.PRICE_ASC);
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

        // Sort-only query parameter and featuredOnly=false also route to CATALOG_FILTERED_SORTED
        ResponseEntity<CatalogPageResponse> descResponse =
                restTemplate.getForEntity(ApiHeaders.PRODUCTS_PATH + "?sort=PRICE_DESC", CatalogPageResponse.class);
        assertThat(descResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(descResponse.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.CATALOG_FILTERED_SORTED.headerValue());
        assertThat(descResponse.getBody()).isNotNull();
        assertThat(descResponse.getBody().hotList()).isFalse();
        assertThat(descResponse.getBody().items()).hasSize(225);
        assertThat(descResponse.getBody().items())
                .isSortedAccordingTo(Comparator.comparing(ProductSummaryResponse::unitPrice).reversed()
                        .thenComparing(ProductSummaryResponse::sku));

        ResponseEntity<CatalogPageResponse> featuredFalseResponse = restTemplate.getForEntity(
                ApiHeaders.PRODUCTS_PATH + "?featuredOnly=false&page=0&size=15",
                CatalogPageResponse.class);
        assertThat(featuredFalseResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(featuredFalseResponse.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.CATALOG_FILTERED_SORTED.headerValue());
        assertThat(featuredFalseResponse.getBody()).isNotNull();
        assertThat(featuredFalseResponse.getBody().items()).hasSize(15);
        assertThat(featuredFalseResponse.getBody().totalElements()).isEqualTo(225L);
    }

    @Test
    void getProductDetailActiveEmitsProductDetailActiveBranch() {
        ResponseEntity<ProductDetailResponse> response = restTemplate.getForEntity(
                ApiHeaders.PRODUCTS_PATH + "/" + StoreDataSeeder.SEED_ACTIVE_SKU,
                ProductDetailResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.PRODUCT_DETAIL_ACTIVE.headerValue());

        ProductDetailResponse detail = response.getBody();
        assertThat(detail).isNotNull();
        assertThat(detail.sku()).isEqualTo(StoreDataSeeder.SEED_ACTIVE_SKU);
        assertThat(detail.status()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(detail.featured()).isTrue();
        assertThat(detail.availableStock()).isPositive();
        assertThat(detail.lowStock()).isFalse();
        assertThat(detail.replacementSkus()).isEmpty();
    }

    @Test
    void getProductDetailDiscontinuedEmitsProductDetailDiscontinuedBranchWithActiveReplacements() {
        ResponseEntity<ProductDetailResponse> response = restTemplate.getForEntity(
                ApiHeaders.PRODUCTS_PATH + "/" + StoreDataSeeder.SEED_DISCONTINUED_SKU,
                ProductDetailResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED.headerValue());

        ProductDetailResponse detail = response.getBody();
        assertThat(detail).isNotNull();
        assertThat(detail.sku()).isEqualTo(StoreDataSeeder.SEED_DISCONTINUED_SKU);
        assertThat(detail.status()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(detail.availableStock()).isZero();
        List<String> replacementSkus = detail.replacementSkus();
        assertThat(replacementSkus).isNotEmpty();

        for (String replacementSku : replacementSkus) {
            ResponseEntity<ProductDetailResponse> replacementResp =
                    restTemplate.getForEntity("/api/products/" + replacementSku, ProductDetailResponse.class);
            assertThat(replacementResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(replacementResp.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                    .isEqualTo(ExecutionBranch.PRODUCT_DETAIL_ACTIVE.headerValue());
            assertThat(replacementResp.getBody()).isNotNull();
            assertThat(replacementResp.getBody().status()).isEqualTo(ProductStatus.ACTIVE);
        }
    }

    @Test
    void getProductDetailUnknownSkuEmits404ProductNotFoundBranchAndApiErrorResponse() {
        ResponseEntity<ApiErrorResponse> response =
                restTemplate.getForEntity("/api/products/SKU-MISSING-999", ApiErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.PRODUCT_NOT_FOUND.headerValue());

        ApiErrorResponse error = response.getBody();
        assertThat(error).isNotNull();
        assertThat(error.status()).isEqualTo(404);
        assertThat(error.errorCode()).isEqualTo("PRODUCT_NOT_FOUND");
        assertThat(error.branch()).isEqualTo(ExecutionBranch.PRODUCT_NOT_FOUND);
        assertThat(error.path()).isEqualTo("/api/products/SKU-MISSING-999");
        assertThat(error.details()).containsEntry("sku", "SKU-MISSING-999");
        assertThat(error.timestamp()).isNotNull();
    }

    @Test
    void invalidPriceRangeAndPaginationReturn400BadRequest() {
        ResponseEntity<ApiErrorResponse> priceError = restTemplate.getForEntity(
                ApiHeaders.PRODUCTS_PATH + "?minPrice=200.00&maxPrice=50.00",
                ApiErrorResponse.class);

        assertThat(priceError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(priceError.getBody()).isNotNull();
        assertThat(priceError.getBody().status()).isEqualTo(400);
        assertThat(priceError.getBody().errorCode()).isEqualTo("BAD_REQUEST");

        ResponseEntity<ApiErrorResponse> pageError = restTemplate.getForEntity(
                ApiHeaders.PRODUCTS_PATH + "?page=-1&size=20",
                ApiErrorResponse.class);
        assertThat(pageError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(pageError.getBody()).isNotNull();
        assertThat(pageError.getBody().status()).isEqualTo(400);
    }
}
