package com.example.aotcache.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import com.example.aotcache.store.seed.StoreDataSeeder;
import com.example.aotcache.store.seed.StoreDatabasePreparer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.actuate.context.ShutdownEndpoint;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class H2StartupWipeAndSeedIntegrationTest {

    @TempDir
    static Path tempDbDir;

    private static Path h2DbFile;
    private static Path staleNestedMarker;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        try {
            h2DbFile = tempDbDir.resolve("retail.mv.db");
            Files.writeString(h2DbFile, "CORRUPTED_PRE_EXISTING_H2_DATA", StandardCharsets.UTF_8);

            Path nested = Files.createDirectories(tempDbDir.resolve("stale-subdir"));
            staleNestedMarker = nested.resolve("leftover.trace.db");
            Files.writeString(staleNestedMarker, "STALE_MARKER", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }

        // Pre-run preparation step wipes stale files and seeds the DB BEFORE store-app boots.
        StoreDatabasePreparer.prepareDatabase(tempDbDir);

        registry.add("store.db.dir", () -> tempDbDir.toAbsolutePath().toString());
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
    private TestRestTemplate restTemplate;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void preparerWipesStaleFilesAndCreatesFreshFileBackedH2DbBeforeAppBoot() throws IOException {
        assertThat(Files.exists(staleNestedMarker))
                .as("Pre-existing stale marker file should have been wiped by StoreDatabasePreparer before app boot")
                .isFalse();

        assertThat(Files.exists(h2DbFile))
                .as("Fresh file-backed H2 retail.mv.db should have been created during pre-run preparation")
                .isTrue();
        assertThat(Files.size(h2DbFile))
                .as("Initialized H2 database file should be significantly larger than the corrupted 30-byte placeholder")
                .isGreaterThan(4_096L);

        try (Stream<Path> entries = Files.list(tempDbDir)) {
            List<String> names = entries.map(p -> p.getFileName().toString()).toList();
            assertThat(names).doesNotContain("stale-subdir");
            assertThat(names).anyMatch(name -> name.startsWith("retail"));
        }
    }

    @Test
    void deterministicallySeedsProductsInventoryPromosAndOrders(@Autowired StoreDataSeeder seeder) {
        assertThat(productRepository.count()).isEqualTo(StoreDataSeeder.TOTAL_PRODUCT_COUNT);
        // Verify idempotency when invoked again on an already-seeded database
        seeder.seedIfEmpty();
        assertThat(productRepository.count()).isEqualTo(StoreDataSeeder.TOTAL_PRODUCT_COUNT);
        assertThat(productRepository.countByFeaturedTrueAndStatus(ProductStatus.ACTIVE))
                .isEqualTo(StoreDataSeeder.FEATURED_PRODUCT_COUNT);
        assertThat(productRepository.countByStatus(ProductStatus.DISCONTINUED)).isEqualTo(25L);
        assertThat(productRepository.countByStatus(ProductStatus.ACTIVE)).isEqualTo(225L);

        // Featured hot item check (aligned with BranchScenarioTemplate.SEED_ACTIVE_SKU / SEED_SECONDARY_ACTIVE_SKU)
        List<ProductEntity> featured = productRepository.findByFeaturedTrueAndStatusOrderBySkuAsc(ProductStatus.ACTIVE);
        assertThat(featured).hasSize(StoreDataSeeder.FEATURED_PRODUCT_COUNT);
        assertThat(featured).extracting(ProductEntity::getSku)
                .contains(StoreDataSeeder.SEED_ACTIVE_SKU, StoreDataSeeder.SEED_SECONDARY_ACTIVE_SKU);

        // Filtered & sorted catalog check
        List<ProductEntity> electronics = productRepository.findFilteredProducts(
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
        ProductEntity discontinued = productRepository.findBySku(StoreDataSeeder.SEED_DISCONTINUED_SKU).orElseThrow();
        assertThat(discontinued.getStatus()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(discontinued.getReplacementSkus()).hasSize(2);
        for (String replacementSku : discontinued.getReplacementSkus()) {
            ProductEntity replacement = productRepository.findBySku(replacementSku).orElseThrow();
            assertThat(replacement.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        }

        // Inventory distribution check (ample, low-stock alert, scarce partial, zero-stock)
        assertThat(inventoryRepository.count()).isEqualTo(StoreDataSeeder.TOTAL_PRODUCT_COUNT);
        assertThat(inventoryRepository.countAmpleStockItems()).isEqualTo(185L);
        assertThat(inventoryRepository.countLowStockNonZeroItems()).isEqualTo(25L);
        assertThat(inventoryRepository.countByAvailableQuantity(0)).isEqualTo(40L);

        InventoryItemEntity hotSku = inventoryRepository.findBySku(StoreDataSeeder.SEED_ACTIVE_SKU).orElseThrow();
        assertThat(hotSku.getAvailableQuantity()).isEqualTo(100_000);
        assertThat(hotSku.isLowStock()).isFalse();

        InventoryItemEntity lowStockSku = inventoryRepository.findBySku(StoreDataSeeder.SEED_LOW_STOCK_SKU).orElseThrow();
        assertThat(lowStockSku.getAvailableQuantity()).isGreaterThan(0);
        assertThat(lowStockSku.isLowStock()).isTrue();

        InventoryItemEntity scarceReserveSku = inventoryRepository.findBySku(StoreDataSeeder.SEED_SCARCE_RESERVE_SKU).orElseThrow();
        assertThat(scarceReserveSku.getAvailableQuantity()).isBetween(1, 49);

        InventoryItemEntity zeroStockSku = inventoryRepository.findBySku(StoreDataSeeder.SEED_OUT_OF_STOCK_SKU).orElseThrow();
        assertThat(zeroStockSku.getAvailableQuantity()).isZero();

        // Promo codes check (valid, minimum-spend, expired, inactive)
        Instant evaluationTime = Instant.parse("2026-03-01T12:00:00Z");
        PromoCodeEntity flash10 = promoCodeRepository.findByCodeIgnoreCase(StoreDataSeeder.SEED_VALID_PROMO_CODE).orElseThrow();
        assertThat(flash10.isValidAt(evaluationTime, new BigDecimal("100.00"))).isTrue();
        assertThat(flash10.isValidAt(evaluationTime, new BigDecimal("10.00"))).isFalse();

        PromoCodeEntity highRoller = promoCodeRepository.findByCode("HIGHROLLER100").orElseThrow();
        assertThat(highRoller.isValidAt(evaluationTime, new BigDecimal("499.99"))).isFalse();
        assertThat(highRoller.isValidAt(evaluationTime, new BigDecimal("500.00"))).isTrue();

        PromoCodeEntity expired = promoCodeRepository.findByCode(StoreDataSeeder.SEED_EXPIRED_PROMO_CODE).orElseThrow();
        assertThat(expired.isValidAt(evaluationTime, new BigDecimal("200.00"))).isFalse();

        PromoCodeEntity disabled = promoCodeRepository.findByCode("DISABLED30").orElseThrow();
        assertThat(disabled.isValidAt(evaluationTime, new BigDecimal("200.00"))).isFalse();

        // Seed orders check (FOUND vs NOT_FOUND and idempotency key lookup)
        OrderEntity foundOrder = orderRepository.findWithItemsById(StoreDataSeeder.SEED_ORDER_ID).orElseThrow();
        assertThat(foundOrder.getCustomerTier()).isEqualTo(CustomerTier.STANDARD);
        assertThat(foundOrder.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(foundOrder.getItems()).hasSize(1);

        OrderEntity vipOrder = orderRepository.findWithItemsById("ord-seed-002").orElseThrow();
        assertThat(vipOrder.isExpedited()).isTrue();
        assertThat(vipOrder.getStatus()).isEqualTo(OrderStatus.EXPEDITED_VIP);
        assertThat(vipOrder.getItems()).hasSize(2);

        assertThat(orderRepository.findByIdempotencyKey(StoreDataSeeder.SEED_REPLAY_IDEMPOTENCY_KEY)).isPresent();
        assertThat(orderRepository.findWithItemsById(StoreDataSeeder.SEED_MISSING_ORDER_ID)).isEmpty();
    }

    @Test
    void storeAppStartupDoesNotWipeOrSeedByItselfWhileStoreDatabasePreparerResetsCleanly(@TempDir Path lifecycleDbDir)
            throws IOException {
        // 1. Starting store-app on an empty directory does NOT wipe markers or seed data on startup
        Path untouchedMarker = lifecycleDbDir.resolve("untouched-on-normal-boot.txt");
        Files.writeString(untouchedMarker, "keep", StandardCharsets.UTF_8);

        try (ConfigurableApplicationContext emptyRun = new SpringApplicationBuilder(StoreApplication.class)
                .web(WebApplicationType.NONE)
                .run("--store.db.dir=" + lifecycleDbDir.toAbsolutePath())) {
            assertThat(Files.exists(untouchedMarker))
                    .as("Normal store-app boot must not waste startup time wiping directory files")
                    .isTrue();
            assertThat(emptyRun.getBean(ProductRepository.class).count())
                    .as("Normal store-app boot must not run StoreDataSeeder during startup")
                    .isZero();
        }

        // 2. Running StoreDatabasePreparer wipes stale files and populates the deterministic dataset
        StoreApplication.main(new String[] {
            StoreDatabasePreparer.PREPARE_DB_ARG,
            "--store.db.dir=" + lifecycleDbDir.toAbsolutePath()
        });
        assertThat(Files.exists(untouchedMarker)).isFalse();

        // 3. Starting store-app now reads the pre-populated dataset and preserves mutations across restarts
        try (ConfigurableApplicationContext firstRun = new SpringApplicationBuilder(StoreApplication.class)
                .web(WebApplicationType.NONE)
                .run("--store.db.dir=" + lifecycleDbDir.toAbsolutePath())) {
            InventoryRepository invRepo = firstRun.getBean(InventoryRepository.class);
            ProductRepository prodRepo = firstRun.getBean(ProductRepository.class);

            assertThat(prodRepo.count()).isEqualTo(StoreDataSeeder.TOTAL_PRODUCT_COUNT);

            InventoryItemEntity item = invRepo.findBySku(StoreDataSeeder.SEED_ACTIVE_SKU).orElseThrow();
            int reserved = item.reserveUpTo(99_999, false, Instant.parse("2026-03-01T12:00:00Z"));
            assertThat(reserved).isEqualTo(99_999);
            invRepo.saveAndFlush(item);

            prodRepo.deleteById(prodRepo.findBySku("SKU-0050").orElseThrow().getId());
            assertThat(prodRepo.count()).isEqualTo(StoreDataSeeder.TOTAL_PRODUCT_COUNT - 1);
        }

        try (ConfigurableApplicationContext restartWithoutPrep = new SpringApplicationBuilder(StoreApplication.class)
                .web(WebApplicationType.NONE)
                .run("--store.db.dir=" + lifecycleDbDir.toAbsolutePath())) {
            InventoryRepository invRepo = restartWithoutPrep.getBean(InventoryRepository.class);
            ProductRepository prodRepo = restartWithoutPrep.getBean(ProductRepository.class);

            assertThat(prodRepo.count()).isEqualTo(StoreDataSeeder.TOTAL_PRODUCT_COUNT - 1);
            assertThat(invRepo.findBySku(StoreDataSeeder.SEED_ACTIVE_SKU).orElseThrow().getAvailableQuantity())
                    .isEqualTo(1);
        }

        // 4. Re-running StoreDatabasePreparer before a new benchmark/test run wipes mutations and restores the seed
        Path betweenRunsMarker = lifecycleDbDir.resolve("leftover.lock.db");
        Files.writeString(betweenRunsMarker, "leftover", StandardCharsets.UTF_8);
        StoreDatabasePreparer.prepareDatabase(lifecycleDbDir);
        assertThat(Files.exists(betweenRunsMarker)).isFalse();

        try (ConfigurableApplicationContext freshRun = new SpringApplicationBuilder(StoreApplication.class)
                .web(WebApplicationType.NONE)
                .run("--store.db.dir=" + lifecycleDbDir.toAbsolutePath())) {
            InventoryRepository invRepo = freshRun.getBean(InventoryRepository.class);
            ProductRepository prodRepo = freshRun.getBean(ProductRepository.class);

            assertThat(prodRepo.count()).isEqualTo(StoreDataSeeder.TOTAL_PRODUCT_COUNT);
            assertThat(invRepo.findBySku(StoreDataSeeder.SEED_ACTIVE_SKU).orElseThrow().getAvailableQuantity())
                    .isEqualTo(100_000);
        }
    }

    @Test
    void exposesActuatorHealthAndConfiguresShutdownEndpoint() {
        ResponseEntity<String> healthResponse = restTemplate.getForEntity("/actuator/health", String.class);
        assertThat(healthResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(healthResponse.getBody()).contains("\"status\":\"UP\"");

        // Verify ShutdownEndpoint bean is active and exposed (GET to /actuator/shutdown returns 405 Method Not Allowed rather than 404)
        assertThat(applicationContext.getBeansOfType(ShutdownEndpoint.class)).hasSize(1);
        ResponseEntity<String> shutdownGet = restTemplate.getForEntity("/actuator/shutdown", String.class);
        assertThat(shutdownGet.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    }
}
