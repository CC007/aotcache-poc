package com.example.aotcache.dbsetup;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.OrderResponse;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ConfigurableApplicationContext;

import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.h2JdbcUrl;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.openH2ValidateContext;
import static com.example.aotcache.dbsetup.StoreDbSetupTestSupport.runDatabaseSetupContext;
import static org.assertj.core.api.Assertions.assertThat;
import static java.util.Objects.requireNonNull;

/** Verifies workload prerequisites independently against two freshly created, validated databases. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SeedDeterminismIntegrationTest {
    private List<Fixtures> setups;

    @BeforeAll
    void prepareDatabases(@TempDir Path tempDir) throws IOException {
        setups = List.of(prepare(tempDir, "first"), prepare(tempDir, "second"));
    }

    private Fixtures prepare(Path tempDir, String name) throws IOException {
        var dir = Files.createDirectory(tempDir.resolve(name));
        runDatabaseSetupContext(dir);
        try (var context = openH2ValidateContext(h2JdbcUrl(dir))) {
            return Fixtures.read(context);
        }
    }

    @Test
    void productFixturesAreStableAndSupportCatalogScenarios() {
        assertThat(setups.getFirst().products()).isEqualTo(setups.getLast().products());
        for (var fixtures : setups) {
            var products = fixtures.products();
            assertThat(products).hasSize(250);
            assertThat(products.values().stream().filter(p -> p.status() == ProductStatus.ACTIVE)).hasSize(225);
            assertThat(products.values().stream().filter(p -> p.status() == ProductStatus.DISCONTINUED)).hasSize(25);
            assertThat(products.values().stream().filter(Product::featured)).hasSize(30);
            var hot = requireNonNull(products.get("SKU-HOT-001"));
            assertThat(hot.name()).isEqualTo("Apex Noise-Canceling Headphones #1");
            assertThat(hot.category()).isEqualTo("ELECTRONICS");
            assertThat(hot.price()).isEqualByComparingTo("79.99");
            assertThat(hot.status()).isEqualTo(ProductStatus.ACTIVE);
            assertThat(hot.featured()).isTrue();
            assertThat(requireNonNull(products.get("SKU-HOT-002")).price()).isEqualByComparingTo("129.99");
            var discontinued = requireNonNull(products.get("SKU-DISC-001"));
            assertThat(discontinued.status()).isEqualTo(ProductStatus.DISCONTINUED);
            assertThat(discontinued.replacements()).containsExactly("SKU-HOT-001", "SKU-0009");
            assertThat(discontinued.replacements()).allSatisfy(sku ->
                    assertThat(requireNonNull(products.get(sku)).status()).isEqualTo(ProductStatus.ACTIVE));
            assertThat(products).doesNotContainKey("SKU-MISSING-999");
        }
    }

    @Test
    void inventoryFixturesAreStableAndSupportReservationScenarios() {
        assertThat(setups.getFirst().inventory()).isEqualTo(setups.getLast().inventory());
        for (var fixtures : setups) {
            var inventory = fixtures.inventory();
            assertThat(inventory).hasSize(250).hasSameSizeAs(fixtures.products());
            assertThat(inventory.keySet()).containsExactlyInAnyOrderElementsOf(fixtures.products().keySet());
            var hot1 = requireNonNull(inventory.get("SKU-HOT-001"));
            var hot2 = requireNonNull(inventory.get("SKU-HOT-002"));
            var low = requireNonNull(inventory.get("SKU-LOW-001"));
            var scarce = requireNonNull(inventory.get("SKU-SCARCE-001"));
            var out = requireNonNull(inventory.get("SKU-OOS-001"));
            var discontinued = requireNonNull(inventory.get("SKU-DISC-001"));
            assertThat(hot1.available()).isEqualTo(100_000);
            assertThat(hot2.available()).isEqualTo(100_000);
            assertThat(low.available()).isEqualTo(6);
            assertThat(low.threshold()).isEqualTo(15);
            assertThat(scarce.available()).isEqualTo(18);
            assertThat(out.available()).isZero();
            assertThat(hot1.reserved()).isEqualTo(1);
            assertThat(hot2.reserved()).isEqualTo(2);
            assertThat(low.reserved()).isEqualTo(4);
            assertThat(scarce.reserved()).isEqualTo(2);
            assertThat(scarce.threshold()).isEqualTo(25);
            assertThat(out.reserved()).isEqualTo(12);
            assertThat(out.threshold()).isEqualTo(10);
            assertThat(discontinued.available()).isZero();
            assertThat(discontinued.reserved()).isZero();
            assertThat(discontinued.threshold()).isEqualTo(5);
            assertThat(inventory.values()).allSatisfy(stock -> assertThat(stock.version()).isZero());
        }
    }

    @Test
    void promotionFixturesAreStableAndSupportPricingScenarios() {
        assertThat(setups.getFirst().promotions()).isEqualTo(setups.getLast().promotions());
        var evaluationTime = Instant.parse("2026-03-01T12:00:00Z");
        for (var fixtures : setups) {
            var promotions = fixtures.promotions();
            assertThat(promotions).hasSize(9);
            var flash = requireNonNull(promotions.get("FLASH10"));
            assertThat(flash.percent()).isEqualByComparingTo("10.00");
            assertThat(flash.minimum()).isEqualByComparingTo("25.00");
            assertThat(flash.active()).isTrue();
            assertThat(flash.starts()).isBefore(evaluationTime);
            assertThat(flash.expires()).isAfter(evaluationTime);
            var highroller = requireNonNull(promotions.get("HIGHROLLER100"));
            var expired = requireNonNull(promotions.get("EXPIRED99"));
            var disabled = requireNonNull(promotions.get("DISABLED30"));
            assertThat(highroller.minimum()).isEqualByComparingTo("500.00");
            assertThat(highroller.flat()).isEqualByComparingTo("100.00");
            assertThat(expired.percent()).isEqualByComparingTo("20.00");
            assertThat(expired.expires()).isBefore(evaluationTime);
            assertThat(disabled.percent()).isEqualByComparingTo("30.00");
            assertThat(disabled.active()).isFalse();
        }
    }

    @Test
    void seedOrdersAndReplayPayloadsAreStable() throws IOException {
        assertThat(setups.getFirst().orders()).isEqualTo(setups.getLast().orders());
        for (var fixtures : setups) {
            var orders = fixtures.orders();
            assertThat(orders).hasSize(10).doesNotContainKey("ord-missing-999");
            var replay = requireNonNull(orders.get("ord-seed-001"));
            assertThat(replay.key()).isEqualTo("idem-seed-replay-001");
            assertThat(replay.customer()).isEqualTo("cust-ord-replay");
            assertThat(replay.lines()).hasSize(1);
            var payload = ContractJson.mapper().readValue(requireNonNull(replay.payload()), OrderResponse.class);
            assertThat(payload.orderId()).isEqualTo("ord-seed-001");
            assertThat(payload.idempotencyKey()).isEqualTo("idem-seed-replay-001");
            assertThat(payload.idempotentReplay()).isTrue();
            assertThat(payload.customerId()).isEqualTo(replay.customer());
            assertThat(payload.subtotal()).isEqualByComparingTo("79.99");
            assertThat(payload.grandTotal()).isEqualByComparingTo("94.38");
            assertThat(replay.tier()).isEqualTo(CustomerTier.STANDARD);
            assertThat(replay.status()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(replay.expedited()).isFalse();
            assertThat(payload.customerTier().name()).isEqualTo(replay.tier().name());
            assertThat(payload.status().name()).isEqualTo(replay.status().name());
            assertThat(payload.expedited()).isEqualTo(replay.expedited());
            assertThat(payload.loyaltyPointsEarned()).isEqualTo(replay.points());
            assertThat(payload.createdAt()).isEqualTo(replay.created());
            assertThat(payload.subtotal()).isEqualByComparingTo(replay.totals().subtotal());
            assertThat(payload.discountTotal()).isEqualByComparingTo(replay.totals().discountTotal());
            assertThat(payload.taxAmount()).isEqualByComparingTo(replay.totals().taxAmount());
            assertThat(payload.shippingFee()).isEqualByComparingTo(replay.totals().shippingFee());
            assertThat(payload.grandTotal()).isEqualByComparingTo(replay.totals().grandTotal());
            var persistedLine = replay.lines().getFirst();
            assertThat(payload.lines()).singleElement().satisfies(line -> {
                assertThat(line.sku()).isEqualTo("SKU-HOT-001").isEqualTo(persistedLine.sku());
                assertThat(line.productName()).isEqualTo(persistedLine.name());
                assertThat(line.quantity()).isEqualTo(1).isEqualTo(persistedLine.quantity());
                assertThat(line.unitPrice()).isEqualByComparingTo(persistedLine.price());
                assertThat(line.lineTotal()).isEqualByComparingTo(persistedLine.total());
            });
            var expedited = requireNonNull(orders.get("ord-seed-002"));
            assertThat(expedited.status()).isEqualTo(OrderStatus.EXPEDITED_VIP);
            assertThat(expedited.lines()).hasSize(2);
        }
    }

    private record Product(String id, String name, String category, String description, BigDecimal price,
            BigDecimal weight, int popularity, boolean featured, ProductStatus status, List<String> replacements,
            Instant created) {}

    private record Stock(String id, int available, int reserved, int threshold, String warehouse, Instant updated,
            @Nullable Long version) {}

    private record Promotion(String id, String description, BigDecimal percent, BigDecimal flat, BigDecimal minimum,
            boolean active, Instant starts, Instant expires, @Nullable Integer maxUses, int currentUses) {}

    private record Order(@Nullable String key, String customer, CustomerTier tier, OrderStatus status, boolean expedited,
            @Nullable String promoCode, OrderTotals totals, int points, @Nullable String payload, Instant created, @Nullable Long version,
            List<Line> lines) {}

    private record Line(String id, String sku, String name, int quantity, BigDecimal price, BigDecimal total) {}

    private record Fixtures(Map<String, Product> products, Map<String, Stock> inventory,
            Map<String, Promotion> promotions, Map<String, Order> orders) {
        static Fixtures read(ConfigurableApplicationContext context) {
            var products = context.getBean(ProductRepository.class).findAll().stream().collect(Collectors.toMap(
                    p -> p.getSku(), p -> new Product(p.getId(), p.getName(), p.getCategory(), p.getDescription(),
                            p.getUnitPrice(), p.getWeightKg(), p.getPopularityScore(), p.isFeatured(), p.getStatus(),
                            p.getReplacementSkus(), p.getCreatedAt())));
            var inventory = context.getBean(InventoryRepository.class).findAll().stream().collect(Collectors.toMap(
                    i -> i.getSku(), i -> new Stock(i.getId(), i.getAvailableQuantity(), i.getReservedQuantity(),
                            i.getLowStockThreshold(), i.getWarehouseCode(), i.getUpdatedAt(), i.getVersion())));
            var promotions = context.getBean(PromoCodeRepository.class).findAll().stream().collect(Collectors.toMap(
                    p -> p.getCode(), p -> new Promotion(p.getId(), p.getDescription(), p.getDiscountPercent(),
                            p.getFlatDiscountAmount(), p.getMinimumSpend(), p.isActive(), p.getStartsAt(),
                            p.getExpiresAt(), p.getMaxUses(), p.getCurrentUses())));
            var repository = context.getBean(OrderRepository.class);
            var orders = repository.findAll().stream().map(o -> repository.findWithItemsById(o.getId()).orElseThrow())
                    .collect(Collectors.toMap(OrderEntity::getId, Fixtures::order));
            return new Fixtures(products, inventory, promotions, orders);
        }

        private static Order order(OrderEntity order) {
            var lines = order.getItems().stream().map(Fixtures::line).toList();
            return new Order(order.getIdempotencyKey(), order.getCustomerId(), order.getCustomerTier(),
                    order.getStatus(), order.isExpedited(), order.getPromoCode(), order.getTotals(),
                    order.getLoyaltyPointsEarned(), order.getCachedResponsePayload(), order.getCreatedAt(),
                    order.getVersion(), lines);
        }

        private static Line line(OrderItemEntity item) {
            return new Line(item.getId(), item.getSku(), item.getProductName(), item.getQuantity(),
                    item.getUnitPrice(), item.getLineTotal());
        }
    }
}
