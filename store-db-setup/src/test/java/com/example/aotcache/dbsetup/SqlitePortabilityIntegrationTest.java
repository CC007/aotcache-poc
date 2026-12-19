package com.example.aotcache.dbsetup;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.validatetest.PersistenceValidateTestConfiguration;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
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
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(
        classes = PersistenceValidateTestConfiguration.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
class SqlitePortabilityIntegrationTest {

    @TempDir
    static Path sqliteDir;

    private static Path sqliteFile;

    @DynamicPropertySource
    static void registerSqliteProperties(DynamicPropertyRegistry registry) {
        sqliteFile = sqliteDir.resolve("retail.sqlite");
        try {
            Files.writeString(sqliteFile, "NOT_A_VALID_SQLITE_HEADER", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }

        StoreDatabaseConfig sqliteConfig = StoreDatabaseConfig.forSqliteFile(sqliteDir, sqliteFile);
        StoreDatabasePreparer.prepare(sqliteConfig);

        registry.add("spring.datasource.url", sqliteConfig::jdbcUrl);
        registry.add("spring.datasource.driver-class-name", sqliteConfig::driverClassName);
        registry.add("spring.datasource.username", sqliteConfig::username);
        registry.add("spring.datasource.password", sqliteConfig::password);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "1");
        registry.add("spring.jpa.open-in-view", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> StoreDatabaseConfig.SQLITE_DIALECT_CLASS_NAME);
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

        assertThat(productRepository.count()).isEqualTo(StoreDatabasePreparer.TOTAL_PRODUCT_COUNT);
        assertThat(inventoryRepository.count()).isEqualTo(StoreDatabasePreparer.TOTAL_PRODUCT_COUNT);
        assertThat(promoCodeRepository.count()).isEqualTo(StoreDatabasePreparer.SEED_PROMO_CODE_COUNT);
        assertThat(orderRepository.count()).isGreaterThanOrEqualTo(StoreDatabasePreparer.SEED_ORDER_COUNT);

        Page<ProductEntity> gamingProducts = productRepository.findFilteredProductsPage(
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
        InventoryItemEntity snapshotA = inventoryRepository.findBySku("SKU-0235").orElseThrow();
        InventoryItemEntity snapshotB = inventoryRepository.findBySku("SKU-0235").orElseThrow();

        int reservedByA = snapshotA.reserveUpTo(5, false, Instant.parse("2026-03-01T15:00:00Z"));
        assertThat(reservedByA).isEqualTo(5);
        InventoryItemEntity updated = inventoryRepository.saveAndFlush(snapshotA);
        assertThat(updated.getVersion()).isGreaterThan(snapshotB.getVersion());

        snapshotB.reserveUpTo(3, false, Instant.parse("2026-03-01T15:00:01Z"));
        assertThatThrownBy(() -> inventoryRepository.saveAndFlush(snapshotB))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        String newOrderId = "ORD-SQLITE-" + UUID.randomUUID();
        OrderEntity order = new OrderEntity(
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
                StoreDatabasePreparer.SEED_ACTIVE_SKU,
                "Apex Noise-Canceling Headphones #1",
                2,
                new BigDecimal("100.00"),
                new BigDecimal("200.00")));

        orderRepository.saveAndFlush(order);

        OrderEntity reloaded = orderRepository.findByIdempotencyKey("sqlite-idem-key-1").orElseThrow();
        assertThat(reloaded.getId()).isEqualTo(newOrderId);
        assertThat(reloaded.getGrandTotal()).isEqualByComparingTo("162.00");
        assertThat(reloaded.getItems()).hasSize(1);
    }
}
