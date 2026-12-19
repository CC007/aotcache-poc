package com.example.aotcache.dbsetup;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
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
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static com.example.aotcache.dbsetup.StoreDatabasePreparerMainTest.SQLITE_DIALECT_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDatabasePreparerMainTest.SQLITE_DRIVER_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ACTIVE_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ORDER_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_PROMO_CODE_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.TOTAL_PRODUCT_COUNT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(
        classes = H2StartupWipeAndSeedIntegrationTest.PersistenceValidateTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
class SqlitePortabilityIntegrationTest {

    @TempDir
    static Path sqliteDir;

    private static Path sqliteFile;

    @DynamicPropertySource
    static void registerSqliteProperties(DynamicPropertyRegistry registry) {
        sqliteFile = sqliteDir.resolve("retail.sqlite").toAbsolutePath().normalize();
        try {
            Files.writeString(sqliteFile, "NOT_A_VALID_SQLITE_HEADER", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }

        var jdbcUrl = "jdbc:sqlite:" + sqliteFile;
        StoreDatabasePreparerMain.main(new String[] {
            "--store.db.dir=" + sqliteDir.toAbsolutePath(),
            "--spring.datasource.url=" + jdbcUrl,
            "--spring.datasource.driver-class-name=" + SQLITE_DRIVER_CLASS_NAME,
            "--spring.datasource.username=",
            "--spring.datasource.password=",
            "--spring.jpa.database-platform=" + SQLITE_DIALECT_CLASS_NAME
        });

        registry.add("spring.datasource.url", () -> jdbcUrl);
        registry.add("spring.datasource.driver-class-name", () -> SQLITE_DRIVER_CLASS_NAME);
        registry.add("spring.datasource.username", () -> "");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "1");
        registry.add("spring.jpa.open-in-view", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> SQLITE_DIALECT_CLASS_NAME);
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
    void bootsCleanlyAgainstPreSeededSqliteDatabaseViaConfigurationAlone() throws IOException {
        assertThat(Files.exists(sqliteFile)).isTrue();
        assertThat(Files.size(sqliteFile)).isGreaterThan(4_096L);

        assertThat(productRepository.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(inventoryRepository.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(promoCodeRepository.count()).isEqualTo(SEED_PROMO_CODE_COUNT);
        assertThat(orderRepository.count()).isGreaterThanOrEqualTo(SEED_ORDER_COUNT);

        var gamingProducts = productRepository.findFilteredProductsPage(
                ProductStatus.ACTIVE,
                "GAMING",
                new BigDecimal("15.00"),
                new BigDecimal("400.00"),
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "unitPrice")));
        assertThat(gamingProducts.getContent()).isNotEmpty();
        assertThat(gamingProducts.getContent().getFirst().getCategory()).isEqualTo("GAMING");
    }

    @Test
    void supportsOrderPersistenceAndOptimisticLockingOnSqlite() {
        var snapshotA = inventoryRepository.findBySku("SKU-0235").orElseThrow();
        var snapshotB = inventoryRepository.findBySku("SKU-0235").orElseThrow();

        var reservedByA = snapshotA.reserveUpTo(5, false, Instant.parse("2026-03-01T15:00:00Z"));
        assertThat(reservedByA).isEqualTo(5);
        var updated = inventoryRepository.saveAndFlush(snapshotA);
        assertThat(updated.getVersion()).isGreaterThan(snapshotB.getVersion());

        snapshotB.reserveUpTo(3, false, Instant.parse("2026-03-01T15:00:01Z"));
        assertThatThrownBy(() -> inventoryRepository.saveAndFlush(snapshotB))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        var newOrderId = "ORD-SQLITE-" + UUID.randomUUID();
        var order = new OrderEntity(
                newOrderId,
                "CUST-SQLITE-01",
                CustomerTier.PLATINUM,
                OrderStatus.EXPEDITED_VIP,
                true,
                "sqlite-idem-key-1",
                "VIP25",
                new BigDecimal("200.00"),
                new BigDecimal("50.00"),
                new BigDecimal("12.00"),
                new BigDecimal("0.00"),
                new BigDecimal("162.00"),
                300,
                "{\"orderId\":\"" + newOrderId + "\"}",
                Instant.parse("2026-03-01T15:05:00Z"));
        order.addItem(new OrderItemEntity(
                UUID.randomUUID().toString(),
                SEED_ACTIVE_SKU,
                "Apex Noise-Canceling Headphones #1",
                2,
                new BigDecimal("100.00"),
                new BigDecimal("200.00")));

        orderRepository.saveAndFlush(order);

        var reloaded = orderRepository.findByIdempotencyKey("sqlite-idem-key-1").orElseThrow();
        assertThat(reloaded.getId()).isEqualTo(newOrderId);
        assertThat(reloaded.getGrandTotal()).isEqualByComparingTo("162.00");
        assertThat(reloaded.getItems()).hasSize(1);
    }
}
