package com.example.aotcache.dbsetup;

import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.DEFAULT_H2_PASSWORD;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.DEFAULT_H2_USERNAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.H2_DRIVER_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.h2JdbcUrl;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.openH2ValidateContext;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.runDatabaseSetupContext;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.FEATURED_PRODUCT_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ACTIVE_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_DISCONTINUED_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_EXPIRED_PROMO_CODE;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_LOW_STOCK_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_MISSING_ORDER_ID;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ORDER_ID;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_OUT_OF_STOCK_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_REPLAY_IDEMPOTENCY_KEY;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_SCARCE_RESERVE_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_SECONDARY_ACTIVE_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_VALID_PROMO_CODE;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.TOTAL_PRODUCT_COUNT;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.store.config.StorePersistenceConfig;
import com.example.aotcache.store.domain.CustomerTier;
import com.example.aotcache.store.domain.OrderStatus;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Verifies the two-phase H2 database setup and runtime validation workflow:
 *
 * <ol>
 *   <li>{@link #runDatabaseSetupBeforeValidateContextBoot()} runs during JUnit's {@code @BeforeAll}
 *       phase (before Spring Test initializes the {@code @SpringBootTest} context): it plants
 *       corrupted/stale files in {@link #tempDbDir}, runs {@code store-db-setup}'s standalone
 *       Spring Boot setup context ({@code ddl-auto=create} + fixture seeding), and closes that
 *       setup context so H2 file locks are released.</li>
 *   <li>{@link #registerValidateProperties(DynamicPropertyRegistry)} strictly binds dynamic H2
 *       datasource and {@code spring.jpa.hibernate.ddl-auto=validate} properties on the separate
 *       {@link PersistenceValidateTestApplication} test context, proving that a downstream
 *       {@code ddl-auto=validate} application (like {@code :store-app}) boots cleanly against the
 *       prepared H2 files and reads the deterministic dataset.</li>
 * </ol>
 */
@SpringBootTest(
        classes = H2StartupWipeAndSeedIntegrationTest.PersistenceValidateTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
class H2StartupWipeAndSeedIntegrationTest {

    /**
     * Minimal non-web JPA test configuration simulating {@code :store-app}'s runtime persistence
     * bootstrap ({@code spring.jpa.hibernate.ddl-auto=validate}) against a database directory that
     * was already initialized by {@code :store-db-setup}.
     *
     * <p>Annotated with {@link SpringBootConfiguration} so {@code @SpringBootTest(classes = ...)}
     * treats it as the standalone root configuration rather than merging
     * {@link StoreDatabasePreparerMain}, and nested inside {@link H2StartupWipeAndSeedIntegrationTest}
     * so {@link StoreDatabasePreparerMain}'s {@link TypeExcludeFilter} ignores it during test
     * classpath component scanning.
     */
    @SpringBootConfiguration
    @ImportAutoConfiguration({
        DataSourceAutoConfiguration.class,
        DataSourceTransactionManagerAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class,
        TransactionAutoConfiguration.class
    })
    @Import(StorePersistenceConfig.class)
    static class PersistenceValidateTestApplication {}

    @TempDir
    @SuppressWarnings("NonFinalStaticField")
    static Path tempDbDir;

    @BeforeAll
    static void runDatabaseSetupBeforeValidateContextBoot() throws IOException {
        var h2DbFile = tempDbDir.resolve("retail.mv.db");
        Files.writeString(h2DbFile, "CORRUPTED_PRE_EXISTING_H2_DATA", StandardCharsets.UTF_8);

        var nested = Files.createDirectories(tempDbDir.resolve("stale-subdir"));
        var staleNestedMarker = nested.resolve("leftover.trace.db");
        Files.writeString(staleNestedMarker, "STALE_MARKER", StandardCharsets.UTF_8);

        // Phase 1: Boot and close store-db-setup's Spring context to wipe stale files,
        // create the schema from :store-persistence entities, and seed deterministic fixtures.
        runDatabaseSetupContext(tempDbDir);
    }

    @DynamicPropertySource
    static void registerValidateProperties(DynamicPropertyRegistry registry) {
        // Phase 2: Purely register properties for the @SpringBootTest ddl-auto=validate context.
        registry.add("spring.datasource.url", () -> h2JdbcUrl(tempDbDir));
        registry.add("spring.datasource.driver-class-name", () -> H2_DRIVER_CLASS_NAME);
        registry.add("spring.datasource.username", () -> DEFAULT_H2_USERNAME);
        registry.add("spring.datasource.password", () -> DEFAULT_H2_PASSWORD);
        registry.add("spring.jpa.open-in-view", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.jdbc.time_zone", () -> "UTC");
    }

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private PromoCodeRepository promoCodeRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void databaseSetupWipesStaleFilesAndCreatesFreshFileBackedH2DbBeforeValidateBoot() throws IOException {
        var h2DbFile = tempDbDir.resolve("retail.mv.db");
        var staleNestedMarker = tempDbDir.resolve("stale-subdir").resolve("leftover.trace.db");
        assertThat(Files.exists(staleNestedMarker))
                .as("Pre-existing stale marker file should have been wiped by store-db-setup")
                .isFalse();

        assertThat(Files.exists(h2DbFile))
                .as("Fresh file-backed H2 retail.mv.db should have been created during database setup")
                .isTrue();
        assertThat(Files.size(h2DbFile))
                .as("Initialized H2 database file should be significantly larger than the corrupted 30-byte placeholder")
                .isGreaterThan(4_096L);

        try (var entries = Files.list(tempDbDir)) {
            var names = entries.map(p -> p.getFileName().toString()).toList();
            assertThat(names).doesNotContain("stale-subdir");
            assertThat(names).anyMatch(name -> name.startsWith("retail"));
        }

        assertThat(applicationContext.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto"))
                .isEqualTo("validate");
    }

    @Test
    void seedsCatalogProductCountsAcrossActiveFeaturedAndDiscontinuedStatuses() {
        assertThat(productRepository.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(productRepository.countByFeaturedTrueAndStatus(ProductStatus.ACTIVE))
                .isEqualTo(FEATURED_PRODUCT_COUNT);
        assertThat(productRepository.countByStatus(ProductStatus.DISCONTINUED)).isEqualTo(25L);
        assertThat(productRepository.countByStatus(ProductStatus.ACTIVE)).isEqualTo(225L);
    }

    @Test
    void seedsFeaturedHotListProductsAndCatalogProjections() {
        var featured = productRepository.findByFeaturedTrueAndStatusOrderBySkuAsc(ProductStatus.ACTIVE);
        assertThat(featured).hasSize(FEATURED_PRODUCT_COUNT);
        assertThat(featured).extracting(ProductEntity::getSku)
                .contains(SEED_ACTIVE_SKU, SEED_SECONDARY_ACTIVE_SKU);

        var catalogProjections = productRepository.findFeaturedCatalogProjections(ProductStatus.ACTIVE);
        assertThat(catalogProjections).hasSize(FEATURED_PRODUCT_COUNT);
        assertThat(catalogProjections.getFirst().sku()).isEqualTo(SEED_ACTIVE_SKU);
        assertThat(catalogProjections.getFirst().availableQuantity()).isEqualTo(100_000);
    }

    @Test
    void seedsFilteredAndSortedActiveCatalogProducts() {
        var electronics = productRepository.findFilteredProducts(
                ProductStatus.ACTIVE,
                "ELECTRONICS",
                new BigDecimal("25.00"),
                new BigDecimal("500.00"),
                Sort.by(Sort.Direction.ASC, "unitPrice"));
        assertThat(electronics).isNotEmpty();
        assertThat(electronics).allSatisfy(product -> {
            assertThat(product.getCategory()).isEqualTo("ELECTRONICS");
            assertThat(product.getStatus()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(product.getUnitPrice()).isBetween(new BigDecimal("25.00"), new BigDecimal("500.00"));
            assertThat(product.getPopularityScore()).isPositive();
        });
    }

    @Test
    void seedsDiscontinuedProductsReferencingActiveReplacementSkus() {
        var discontinued = productRepository.findBySku(SEED_DISCONTINUED_SKU).orElseThrow();
        assertThat(discontinued.getStatus()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(discontinued.getReplacementSkus()).hasSize(2);
        for (var replacementSku : discontinued.getReplacementSkus()) {
            var replacement = productRepository.findBySku(replacementSku).orElseThrow();
            assertThat(replacement.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        }
    }

    @Test
    void seedsInventoryAcrossAmpleLowStockScarceAndOutOfStockTiers() {
        assertThat(inventoryRepository.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(inventoryRepository.countAmpleStockItems()).isEqualTo(189L);
        assertThat(inventoryRepository.countLowStockNonZeroItems()).isEqualTo(21L);
        assertThat(inventoryRepository.countByAvailableQuantity(0)).isEqualTo(40L);

        var hotSku = inventoryRepository.findBySku(SEED_ACTIVE_SKU).orElseThrow();
        assertThat(hotSku.getAvailableQuantity()).isEqualTo(100_000);
        assertThat(hotSku.isLowStock()).isFalse();

        var lowStockSku = inventoryRepository.findBySku(SEED_LOW_STOCK_SKU).orElseThrow();
        assertThat(lowStockSku.getAvailableQuantity()).isGreaterThan(0);
        assertThat(lowStockSku.isLowStock()).isTrue();

        var scarceReserveSku = inventoryRepository.findBySku(SEED_SCARCE_RESERVE_SKU).orElseThrow();
        assertThat(scarceReserveSku.getAvailableQuantity()).isBetween(1, 49);

        var zeroStockSku = inventoryRepository.findBySku(SEED_OUT_OF_STOCK_SKU).orElseThrow();
        assertThat(zeroStockSku.getAvailableQuantity()).isZero();
    }

    @Test
    void seedsActiveHighMinimumExpiredAndDisabledPromoCodes() {
        var evaluationTime = Instant.parse("2026-03-01T12:00:00Z");

        var flash10 = promoCodeRepository.findByCodeIgnoreCase(SEED_VALID_PROMO_CODE).orElseThrow();
        assertThat(flash10.isValidAt(evaluationTime, new BigDecimal("100.00"))).isTrue();
        assertThat(flash10.isValidAt(evaluationTime, new BigDecimal("10.00"))).isFalse();

        var highRoller = promoCodeRepository.findByCodeIgnoreCase("HIGHROLLER100").orElseThrow();
        assertThat(highRoller.isValidAt(evaluationTime, new BigDecimal("499.99"))).isFalse();
        assertThat(highRoller.isValidAt(evaluationTime, new BigDecimal("500.00"))).isTrue();

        var expired = promoCodeRepository.findByCodeIgnoreCase(SEED_EXPIRED_PROMO_CODE).orElseThrow();
        assertThat(expired.isValidAt(evaluationTime, new BigDecimal("200.00"))).isFalse();

        var disabled = promoCodeRepository.findByCodeIgnoreCase("DISABLED30").orElseThrow();
        assertThat(disabled.isValidAt(evaluationTime, new BigDecimal("200.00"))).isFalse();
    }

    @Test
    void seedsStandardVipAndIdempotentReplayOrdersWithSerializedPayloads() throws IOException {
        var foundOrder = orderRepository.findWithItemsById(SEED_ORDER_ID).orElseThrow();
        assertThat(foundOrder.getCustomerTier()).isEqualTo(CustomerTier.STANDARD);
        assertThat(foundOrder.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(foundOrder.getTotals().subtotal()).isEqualByComparingTo("79.99");
        assertThat(foundOrder.getItems()).hasSize(1);
        assertThat(foundOrder.getCachedResponsePayload()).isNotBlank();

        var cachedReplay = ContractJson.mapper()
                .readValue(requireNonNull(foundOrder.getCachedResponsePayload()), OrderResponse.class);
        assertThat(cachedReplay.orderId()).isEqualTo(SEED_ORDER_ID);
        assertThat(cachedReplay.idempotencyKey()).isEqualTo(SEED_REPLAY_IDEMPOTENCY_KEY);
        assertThat(cachedReplay.idempotentReplay()).isTrue();

        var vipOrder = orderRepository.findWithItemsById("ord-seed-002").orElseThrow();
        assertThat(vipOrder.isExpedited()).isTrue();
        assertThat(vipOrder.getStatus()).isEqualTo(OrderStatus.EXPEDITED_VIP);
        assertThat(vipOrder.getItems()).hasSize(2);

        assertThat(orderRepository.findByIdempotencyKey(SEED_REPLAY_IDEMPOTENCY_KEY)).isPresent();
        assertThat(orderRepository.findWithItemsById(SEED_MISSING_ORDER_ID)).isEmpty();
    }

    @Test
    void ddlValidateRequiresInitializedDatabaseAndPreservesMutationsUntilSetupRunsAgain(@TempDir Path lifecycleDbDir)
            throws IOException {
        var jdbcUrl = h2JdbcUrl(lifecycleDbDir);

        // 1. Starting JPA with ddl-auto=validate on an uninitialized directory fails schema validation without wiping files
        var untouchedMarker = lifecycleDbDir.resolve("untouched-on-normal-boot.txt");
        Files.writeString(untouchedMarker, "keep", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> openH2ValidateContext(jdbcUrl))
                .hasRootCauseMessage("Schema-validation: missing table [inventory_items]");
        assertThat(Files.exists(untouchedMarker))
                .as("Normal ddl-auto=validate boot must not wipe directory files")
                .isTrue();

        // 2. Running store-db-setup's Spring context wipes stale files and populates the deterministic dataset
        runDatabaseSetupContext(lifecycleDbDir);
        assertThat(Files.exists(untouchedMarker)).isFalse();

        // 3. Starting JPA with ddl-auto=validate now validates the schema, reads the dataset, and preserves mutations across restarts
        try (var firstRun = openH2ValidateContext(jdbcUrl)) {
            var invRepo = firstRun.getBean(InventoryRepository.class);
            var prodRepo = firstRun.getBean(ProductRepository.class);

            assertThat(prodRepo.count()).isEqualTo(TOTAL_PRODUCT_COUNT);

            var item = invRepo.findBySku(SEED_ACTIVE_SKU).orElseThrow();
            var reserved = item.reserveUpTo(99_999, false, Instant.parse("2026-03-01T12:00:00Z"));
            assertThat(reserved).isEqualTo(99_999);
            invRepo.saveAndFlush(item);
        }

        try (var restartWithoutSetup = openH2ValidateContext(jdbcUrl)) {
            var invRepo = restartWithoutSetup.getBean(InventoryRepository.class);
            assertThat(invRepo.findBySku(SEED_ACTIVE_SKU).orElseThrow().getAvailableQuantity())
                    .isEqualTo(1);
        }

        // 4. Re-running store-db-setup's context before a new benchmark/test trial wipes mutations and restores the seed
        var betweenRunsMarker = lifecycleDbDir.resolve("leftover.lock.db");
        Files.writeString(betweenRunsMarker, "leftover", StandardCharsets.UTF_8);
        runDatabaseSetupContext(lifecycleDbDir);
        assertThat(Files.exists(betweenRunsMarker)).isFalse();

        try (var freshRun = openH2ValidateContext(jdbcUrl)) {
            var invRepo = freshRun.getBean(InventoryRepository.class);
            var prodRepo = freshRun.getBean(ProductRepository.class);

            assertThat(prodRepo.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
            assertThat(invRepo.findBySku(SEED_ACTIVE_SKU).orElseThrow().getAvailableQuantity())
                    .isEqualTo(100_000);
        }
    }
}
