package com.example.aotcache.dbsetup;

import static com.example.aotcache.dbsetup.H2StartupWipeAndSeedIntegrationTest.PersistenceValidateTestApplication;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.SQLITE_DIALECT_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.SQLITE_DRIVER_CLASS_NAME;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.runDatabaseSetupContext;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.sqliteJdbcUrl;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.FEATURED_PRODUCT_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ACTIVE_SKU;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_ORDER_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.SEED_PROMO_CODE_COUNT;
import static com.example.aotcache.dbsetup.StoreSeedDataInitializer.TOTAL_PRODUCT_COUNT;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.aotcache.store.domain.CustomerTier;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
import com.example.aotcache.store.domain.OrderStatus;
import com.example.aotcache.store.domain.OrderTotals;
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
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Verifies cross-database JPA portability against SQLite using a two-phase Spring Boot context
 * lifecycle without vendor-specific SQL:
 *
 * <ol>
 *   <li>{@link #prepareSqliteDatabaseBeforeValidateContextBoot()} runs during JUnit's
 *       {@code @BeforeAll} phase (before Spring Test initializes the {@code @SpringBootTest}
 *       context): it writes an invalid placeholder file into {@link #sqliteDir}, boots
 *       {@link StoreDatabasePreparerMain} via Spring Boot's {@code SpringApplicationBuilder}
 *       configured for SQLite ({@code ddl-auto=create} + fixture seeding), and closes that setup
 *       context to release the SQLite file handle.</li>
 *   <li>{@link #registerSqliteValidateProperties(DynamicPropertyRegistry)} strictly binds dynamic
 *       SQLite datasource and {@code spring.jpa.hibernate.ddl-auto=validate} properties on the
 *       {@link PersistenceValidateTestApplication} test context, verifying that the auto-generated
 *       SQLite schema passes Hibernate validation and supports JPQL queries, order persistence, and
 *       {@code @Version} optimistic locking.</li>
 * </ol>
 */
@SpringBootTest(
        classes = PersistenceValidateTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
class SqlitePortabilityIntegrationTest {

    @TempDir
    @SuppressWarnings("NonFinalStaticField")
    static Path sqliteDir;

    @BeforeAll
    static void prepareSqliteDatabaseBeforeValidateContextBoot() throws IOException {
        var sqliteFile = sqliteDir.resolve("retail.sqlite").toAbsolutePath().normalize();
        Files.writeString(sqliteFile, "NOT_A_VALID_SQLITE_HEADER", StandardCharsets.UTF_8);

        // Phase 1: Boot and close StoreDatabasePreparerMain's Spring context with SQLite property
        // overrides to wipe the corrupted file, create the SQLite schema, and seed fixtures.
        runDatabaseSetupContext(sqliteDir, Map.of(
                "spring.datasource.url", sqliteJdbcUrl(sqliteFile),
                "spring.datasource.driver-class-name", SQLITE_DRIVER_CLASS_NAME,
                "spring.datasource.username", "",
                "spring.datasource.password", "",
                "spring.jpa.database-platform", SQLITE_DIALECT_CLASS_NAME));
    }

    @DynamicPropertySource
    static void registerSqliteValidateProperties(DynamicPropertyRegistry registry) {
        // Phase 2: Purely register properties for the @SpringBootTest ddl-auto=validate context.
        registry.add("spring.datasource.url", () -> sqliteJdbcUrl(sqliteDir.resolve("retail.sqlite")));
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
    void bootsCleanlyWithDdlValidateAgainstPreSeededSqliteDatabase() throws IOException {
        var sqliteFile = sqliteDir.resolve("retail.sqlite").toAbsolutePath().normalize();
        assertThat(Files.exists(sqliteFile)).isTrue();
        assertThat(Files.size(sqliteFile)).isGreaterThan(4_096L);
        assertThat(productRepository.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(inventoryRepository.count()).isEqualTo(TOTAL_PRODUCT_COUNT);
        assertThat(promoCodeRepository.count()).isEqualTo(SEED_PROMO_CODE_COUNT);
        assertThat(orderRepository.count()).isGreaterThanOrEqualTo(SEED_ORDER_COUNT);
    }

    @Test
    void sqliteSupportsFeaturedAndFilteredCatalogQueries() {
        var featured = productRepository.findFeaturedCatalogProjections(ProductStatus.ACTIVE);
        assertThat(featured).hasSize(FEATURED_PRODUCT_COUNT);
        assertThat(featured.getFirst().sku()).isEqualTo(SEED_ACTIVE_SKU);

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
    void detectsStaleInventoryUpdatesOnSqlite() {
        var snapshotA = inventoryRepository.findBySku("SKU-0235").orElseThrow();
        var snapshotB = inventoryRepository.findBySku("SKU-0235").orElseThrow();

        var reservedByA = snapshotA.reserveUpTo(5, false, Instant.parse("2026-03-01T15:00:00Z"));
        assertThat(reservedByA).isEqualTo(5);
        var updated = inventoryRepository.saveAndFlush(snapshotA);
        assertThat(requireNonNull(updated.getVersion())).isGreaterThan(requireNonNull(snapshotB.getVersion()));

        snapshotB.reserveUpTo(3, false, Instant.parse("2026-03-01T15:00:01Z"));
        assertThatThrownBy(() -> inventoryRepository.saveAndFlush(snapshotB))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    void persistsOrdersWithRecordEmbeddableTotalsOnSqlite() {
        var newOrderId = "ORD-SQLITE-" + UUID.randomUUID();
        var totals = new OrderTotals(
                new BigDecimal("200.00"),
                new BigDecimal("50.00"),
                new BigDecimal("12.00"),
                new BigDecimal("0.00"),
                new BigDecimal("162.00"));
        var order = new OrderEntity(
                newOrderId,
                "CUST-SQLITE-01",
                CustomerTier.PLATINUM,
                OrderStatus.EXPEDITED_VIP,
                true,
                "sqlite-idem-key-1",
                "VIP25",
                totals,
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
        assertThat(reloaded.getTotals().subtotal()).isEqualByComparingTo("200.00");
        assertThat(reloaded.getTotals().discountTotal()).isEqualByComparingTo("50.00");
        assertThat(reloaded.getTotals().taxAmount()).isEqualByComparingTo("12.00");
        assertThat(reloaded.getTotals().shippingFee()).isEqualByComparingTo("0.00");
        assertThat(reloaded.getGrandTotal()).isEqualByComparingTo("162.00");
        assertThat(reloaded.getItems()).hasSize(1);
    }
}
