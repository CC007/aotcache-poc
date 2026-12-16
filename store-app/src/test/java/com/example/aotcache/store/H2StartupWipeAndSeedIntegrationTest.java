package com.example.aotcache.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.store.domain.CustomerOrderEntity;
import com.example.aotcache.store.domain.CustomerTier;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.ProductStatus;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import com.example.aotcache.store.seed.StoreDataSeeder;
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
import org.springframework.boot.actuate.context.ShutdownEndpoint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class H2StartupWipeAndSeedIntegrationTest {

    @TempDir
    static Path tempDbDir;

    private static Path staleH2File;
    private static Path staleNestedMarker;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        try {
            staleH2File = tempDbDir.resolve("retail.mv.db");
            Files.writeString(staleH2File, "CORRUPTED_PRE_EXISTING_H2_DATA", StandardCharsets.UTF_8);

            Path nested = Files.createDirectories(tempDbDir.resolve("stale-subdir"));
            staleNestedMarker = nested.resolve("leftover.trace.db");
            Files.writeString(staleNestedMarker, "STALE_MARKER", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }

        registry.add("store.db.dir", () -> tempDbDir.toAbsolutePath().toString());
        registry.add("store.db.clean-on-startup", () -> "true");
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
    void wipesStaleFilesBeforeDataSourceInitAndCreatesFreshFileBackedH2Db() throws IOException {
        assertThat(Files.exists(staleNestedMarker))
                .as("Pre-existing stale marker file should have been wiped before DataSource startup")
                .isFalse();

        assertThat(Files.exists(staleH2File))
                .as("Fresh file-backed H2 retail.mv.db should have been created by H2")
                .isTrue();
        assertThat(Files.size(staleH2File))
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

        // Featured hot item check
        List<ProductEntity> featured = productRepository.findByFeaturedTrueAndStatusOrderBySkuAsc(ProductStatus.ACTIVE);
        assertThat(featured).hasSize(StoreDataSeeder.FEATURED_PRODUCT_COUNT);
        assertThat(featured.getFirst().getSku()).isEqualTo("SKU-0001");

        // Filtered & sorted catalog check
        List<ProductEntity> electronics = productRepository.findFilteredProducts(
                ProductStatus.ACTIVE,
                "ELECTRONICS",
                new BigDecimal("20.00"),
                new BigDecimal("350.00"),
                Sort.by(Sort.Direction.ASC, "basePrice"));
        assertThat(electronics).isNotEmpty();
        assertThat(electronics).allSatisfy(p -> {
            assertThat(p.getCategory()).isEqualTo("ELECTRONICS");
            assertThat(p.getStatus()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(p.getBasePrice()).isBetween(new BigDecimal("20.00"), new BigDecimal("350.00"));
        });

        // Discontinued product with active replacement SKUs check
        ProductEntity discontinued = productRepository.findBySku("SKU-0205").orElseThrow();
        assertThat(discontinued.getStatus()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(discontinued.getReplacementSkus()).hasSize(2);
        for (String replacementSku : discontinued.getReplacementSkus()) {
            ProductEntity replacement = productRepository.findBySku(replacementSku).orElseThrow();
            assertThat(replacement.getStatus()).isEqualTo(ProductStatus.ACTIVE);
        }

        // Inventory distribution check (healthy, low-stock alert, zero-stock, and deep perf reserve stock)
        assertThat(inventoryRepository.count()).isEqualTo(StoreDataSeeder.TOTAL_PRODUCT_COUNT);
        InventoryItemEntity deepReserveSku = inventoryRepository.findBySku("SKU-0230").orElseThrow();
        assertThat(deepReserveSku.getAvailableQuantity()).isEqualTo(100_000);
        assertThat(deepReserveSku.isLowStock()).isFalse();

        InventoryItemEntity lowStockSku = inventoryRepository.findBySku("SKU-0175").orElseThrow();
        assertThat(lowStockSku.getAvailableQuantity()).isGreaterThan(0);
        assertThat(lowStockSku.isLowStock()).isTrue();

        InventoryItemEntity zeroStockSku = inventoryRepository.findBySku("SKU-0195").orElseThrow();
        assertThat(zeroStockSku.getAvailableQuantity()).isZero();

        // Promo codes check (valid, minimum-spend, expired, inactive)
        Instant evaluationTime = Instant.parse("2026-03-01T12:00:00Z");
        PromoCodeEntity flash15 = promoCodeRepository.findByCodeIgnoreCase("flash15").orElseThrow();
        assertThat(flash15.isValidAt(evaluationTime, new BigDecimal("100.00"))).isTrue();
        assertThat(flash15.isValidAt(evaluationTime, new BigDecimal("40.00"))).isFalse();

        PromoCodeEntity highRoller = promoCodeRepository.findByCode("HIGHROLLER100").orElseThrow();
        assertThat(highRoller.isValidAt(evaluationTime, new BigDecimal("499.99"))).isFalse();
        assertThat(highRoller.isValidAt(evaluationTime, new BigDecimal("500.00"))).isTrue();

        PromoCodeEntity expired = promoCodeRepository.findByCode("EXPIRED20").orElseThrow();
        assertThat(expired.isValidAt(evaluationTime, new BigDecimal("200.00"))).isFalse();

        PromoCodeEntity disabled = promoCodeRepository.findByCode("DISABLED30").orElseThrow();
        assertThat(disabled.isValidAt(evaluationTime, new BigDecimal("200.00"))).isFalse();

        // Seed orders check (FOUND vs NOT_FOUND and idempotency key lookup)
        CustomerOrderEntity foundOrder = orderRepository.findWithLinesById("ORD-SEED-0001").orElseThrow();
        assertThat(foundOrder.getCustomerTier()).isEqualTo(CustomerTier.STANDARD);
        assertThat(foundOrder.getLines()).hasSize(2);
        assertThat(orderRepository.findWithLinesById("ORD-SEED-0002").orElseThrow().isExpedited()).isTrue();
        assertThat(orderRepository.findByIdempotencyKey("seed-idem-0001")).isPresent();
        assertThat(orderRepository.findWithLinesById("ORD-MISSING-9999")).isEmpty();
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
