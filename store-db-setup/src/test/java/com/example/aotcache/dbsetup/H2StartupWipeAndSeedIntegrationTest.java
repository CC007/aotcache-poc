package com.example.aotcache.dbsetup;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static com.example.aotcache.dbsetup.StoreDatabasePreparer.FEATURED_PRODUCT_COUNT;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_ACTIVE_SKU;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_DISCONTINUED_SKU;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_EXPIRED_PROMO_CODE;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_LOW_STOCK_SKU;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_MISSING_ORDER_ID;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_ORDER_ID;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_OUT_OF_STOCK_SKU;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_REPLAY_IDEMPOTENCY_KEY;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_SCARCE_RESERVE_SKU;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_SECONDARY_ACTIVE_SKU;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.SEED_VALID_PROMO_CODE;
import static com.example.aotcache.dbsetup.StoreDatabasePreparer.TOTAL_PRODUCT_COUNT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(
        classes = H2StartupWipeAndSeedIntegrationTest.PersistenceValidateTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
class H2StartupWipeAndSeedIntegrationTest {

    /**
     * Minimal JPA test slice verifying {@code spring.jpa.hibernate.ddl-auto=validate} against
     * databases prepared by {@code StoreDatabasePreparer} without component-scanning
     * {@link StoreDatabasePreparerMain}.
     */
    @SpringBootConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration({
        DataSourceAutoConfiguration.class,
        DataSourceTransactionManagerAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class,
        TransactionAutoConfiguration.class
    })
    @EntityScan(basePackageClasses = ProductEntity.class)
    @EnableJpaRepositories(basePackageClasses = ProductRepository.class)
    static class PersistenceValidateTestApplication {}

    @TempDir
    static Path tempDbDir;

    private static Path h2DbFile;
    private static Path staleNestedMarker;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        try {
            h2DbFile = tempDbDir.resolve("retail.mv.db");
            Files.writeString(h2DbFile, "CORRUPTED_PRE_EXISTING_H2_DATA", StandardCharsets.UTF_8);

            var nested = Files.createDirectories(tempDbDir.resolve("stale-subdir"));
            staleNestedMarker = nested.resolve("leftover.trace.db");
            Files.writeString(staleNestedMarker, "STALE_MARKER", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }

        // Pre-run preparation step in :store-db-setup wipes stale files and seeds the DB BEFORE ddl-auto=validate boot.
        var h2Config = StoreDatabaseConfig.forH2Directory(tempDbDir);
        StoreDatabasePreparer.prepare(h2Config);

        registry.add("spring.datasource.url", h2Config::jdbcUrl);
        registry.add("spring.datasource.driver-class-name", h2Config::driverClassName);
        registry.add("spring.datasource.username", h2Config::username);
        registry.add("spring.datasource.password", h2Config::password);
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

    @Test
    void preparerWipesStaleFilesAndCreatesFreshFileBackedH2DbBeforeValidateBoot() throws IOException {
        assertThat(Files.exists(staleNestedMarker))
                .as("Pre-existing stale marker file should have been wiped by StoreDatabasePreparer")
                .isFalse();

        assertThat(Files.exists(h2DbFile))
                .as("Fresh file-backed H2 retail.mv.db should have been created during pre-run preparation")
                .isTrue();
        assertThat(Files.size(h2DbFile))
                .as("Initialized H2 database file should be significantly larger than the corrupted 30-byte placeholder")
                .isGreaterThan(4_096L);

        try (var entries = Files.list(tempDbDir)) {
            var names = entries.map(p -> p.getFileName().toString()).toList();
            assertThat(names).doesNotContain("stale-subdir");
            assertThat(names).anyMatch(name -> name.startsWith("retail"));
        }
    }

    @Test
    void validatesSchemaAndReadsDeterministicSeedDatasetFromStoreDbSetup() throws IOException {
        assertThat(productRepository.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(productRepository.countByFeaturedTrueAndStatus(ProductStatus.ACTIVE))
                .isEqualTo(FEATURED_PRODUCT_COUNT);
        assertThat(productRepository.countByStatus(ProductStatus.DISCONTINUED)).isEqualTo(25L);
        assertThat(productRepository.countByStatus(ProductStatus.ACTIVE)).isEqualTo(225L);

        // Featured hot item check (aligned with BranchScenarioTemplate.SEED_ACTIVE_SKU / SEED_SECONDARY_ACTIVE_SKU)
        var featured = productRepository.findByFeaturedTrueAndStatusOrderBySkuAsc(ProductStatus.ACTIVE);
        assertThat(featured).hasSize(FEATURED_PRODUCT_COUNT);
        assertThat(featured).extracting(ProductEntity::getSku)
                .contains(SEED_ACTIVE_SKU, SEED_SECONDARY_ACTIVE_SKU);

        // Filtered & sorted catalog check
        var electronics = productRepository.findFilteredProducts(
                ProductStatus.ACTIVE,
                "ELECTRONICS",
                new BigDecimal("25.00"),
                new BigDecimal("500.00"),
                Sort.by(Sort.Direction.ASC, "unitPrice"));
        assertThat(electronics).isNotEmpty();
        assertThat(electronics).allSatisfy(p -> {
            assertThat(p.getCategory()).isEqualTo("ELECTRONICS");
            assertThat(p.getStatus()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(p.getUnitPrice()).isBetween(new BigDecimal("25.00"), new BigDecimal("500.00"));
            assertThat(p.getPopularityScore()).isPositive();
        });

        // Discontinued product with active replacement SKUs check
        var discontinued = productRepository.findBySku(SEED_DISCONTINUED_SKU).orElseThrow();
        assertThat(discontinued.getStatus()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(discontinued.getReplacementSkus()).hasSize(2);
        for (var replacementSku : discontinued.getReplacementSkus()) {
            var replacement = productRepository.findBySku(replacementSku).orElseThrow();
            assertThat(replacement.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        }

        // Inventory distribution check (ample, low-stock alert, scarce partial, zero-stock)
        assertThat(inventoryRepository.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(inventoryRepository.countAmpleStockItems()).isEqualTo(185L);
        assertThat(inventoryRepository.countLowStockNonZeroItems()).isEqualTo(25L);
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

        // Promo codes check (valid, minimum-spend, expired, inactive)
        var evaluationTime = Instant.parse("2026-03-01T12:00:00Z");
        var flash10 = promoCodeRepository.findByCodeIgnoreCase(SEED_VALID_PROMO_CODE).orElseThrow();
        assertThat(flash10.isValidAt(evaluationTime, new BigDecimal("100.00"))).isTrue();
        assertThat(flash10.isValidAt(evaluationTime, new BigDecimal("10.00"))).isFalse();

        var highRoller = promoCodeRepository.findByCode("HIGHROLLER100").orElseThrow();
        assertThat(highRoller.isValidAt(evaluationTime, new BigDecimal("499.99"))).isFalse();
        assertThat(highRoller.isValidAt(evaluationTime, new BigDecimal("500.00"))).isTrue();

        var expired = promoCodeRepository.findByCode(SEED_EXPIRED_PROMO_CODE).orElseThrow();
        assertThat(expired.isValidAt(evaluationTime, new BigDecimal("200.00"))).isFalse();

        var disabled = promoCodeRepository.findByCode("DISABLED30").orElseThrow();
        assertThat(disabled.isValidAt(evaluationTime, new BigDecimal("200.00"))).isFalse();

        // Seed orders check (FOUND vs NOT_FOUND and idempotency key replay payload)
        var foundOrder = orderRepository.findWithItemsById(SEED_ORDER_ID).orElseThrow();
        assertThat(foundOrder.getCustomerTier()).isEqualTo(CustomerTier.STANDARD);
        assertThat(foundOrder.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(foundOrder.getItems()).hasSize(1);
        assertThat(foundOrder.getCachedResponsePayload()).isNotBlank();
        var cachedReplay = ContractJson.mapper()
                .readValue(foundOrder.getCachedResponsePayload(), OrderResponse.class);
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
    void ddlValidateRequiresPrePreparedDatabaseAndPreservesMutationsUntilRePrepared(@TempDir Path lifecycleDbDir)
            throws IOException {
        var config = StoreDatabaseConfig.forH2Directory(lifecycleDbDir);

        // 1. Starting JPA with ddl-auto=validate on an unprepared directory fails schema validation without wiping files
        var untouchedMarker = lifecycleDbDir.resolve("untouched-on-normal-boot.txt");
        Files.writeString(untouchedMarker, "keep", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> runPersistenceValidateContext(config))
                .hasRootCauseMessage("Schema-validation: missing table [inventory_items]");
        assertThat(Files.exists(untouchedMarker))
                .as("Normal ddl-auto=validate boot must not wipe directory files")
                .isTrue();

        // 2. Running StoreDatabasePreparer (:store-db-setup) wipes stale files and populates the deterministic dataset
        StoreDatabasePreparer.prepare(lifecycleDbDir);
        assertThat(Files.exists(untouchedMarker)).isFalse();

        // 3. Starting JPA with ddl-auto=validate now validates the schema, reads the dataset, and preserves mutations across restarts
        try (var firstRun = runPersistenceValidateContext(config)) {
            var invRepo = firstRun.getBean(InventoryRepository.class);
            var prodRepo = firstRun.getBean(ProductRepository.class);

            assertThat(prodRepo.count()).isEqualTo(TOTAL_PRODUCT_COUNT);

            var item = invRepo.findBySku(SEED_ACTIVE_SKU).orElseThrow();
            var reserved = item.reserveUpTo(99_999, false, Instant.parse("2026-03-01T12:00:00Z"));
            assertThat(reserved).isEqualTo(99_999);
            invRepo.saveAndFlush(item);

            prodRepo.deleteById(prodRepo.findBySku("SKU-0050").orElseThrow().getId());
            assertThat(prodRepo.count()).isEqualTo(TOTAL_PRODUCT_COUNT - 1);
        }

        try (var restartWithoutPrep = runPersistenceValidateContext(config)) {
            var invRepo = restartWithoutPrep.getBean(InventoryRepository.class);
            var prodRepo = restartWithoutPrep.getBean(ProductRepository.class);

            assertThat(prodRepo.count()).isEqualTo(TOTAL_PRODUCT_COUNT - 1);
            assertThat(invRepo.findBySku(SEED_ACTIVE_SKU).orElseThrow().getAvailableQuantity())
                    .isEqualTo(1);
        }

        // 4. Re-running StoreDatabasePreparer before a new benchmark/test run wipes mutations and restores the seed
        var betweenRunsMarker = lifecycleDbDir.resolve("leftover.lock.db");
        Files.writeString(betweenRunsMarker, "leftover", StandardCharsets.UTF_8);
        StoreDatabasePreparer.prepare(lifecycleDbDir);
        assertThat(Files.exists(betweenRunsMarker)).isFalse();

        try (var freshRun = runPersistenceValidateContext(config)) {
            var invRepo = freshRun.getBean(InventoryRepository.class);
            var prodRepo = freshRun.getBean(ProductRepository.class);

            assertThat(prodRepo.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
            assertThat(invRepo.findBySku(SEED_ACTIVE_SKU).orElseThrow().getAvailableQuantity())
                    .isEqualTo(100_000);
        }
    }

    private static ConfigurableApplicationContext runPersistenceValidateContext(StoreDatabaseConfig config) {
        return new SpringApplicationBuilder(PersistenceValidateTestApplication.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .run(
                        "--spring.datasource.url=" + config.jdbcUrl(),
                        "--spring.datasource.driver-class-name=" + config.driverClassName(),
                        "--spring.datasource.username=" + config.username(),
                        "--spring.datasource.password=" + config.password(),
                        "--spring.jpa.open-in-view=false",
                        "--spring.jpa.hibernate.ddl-auto=validate",
                        "--spring.jpa.properties.hibernate.jdbc.time_zone=UTC");
    }
}
