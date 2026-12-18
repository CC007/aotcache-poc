package com.example.aotcache.store.repository;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
import com.example.aotcache.store.domain.OrderTotals;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EntityManager;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:storejpaslice;DB_CLOSE_DELAY=-1",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
class StoreJpaRepositoriesSliceTest {

    @SpringBootConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ProductEntity.class)
    @EnableJpaRepositories(basePackageClasses = ProductRepository.class)
    static class PersistenceSliceTestApplication {}

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private PromoCodeRepository promoCodeRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void enforcesRepositoryStereotypesEntityImmutabilityAndRecordEmbeddableProjections() {
        assertThat(ProductRepository.class.isAnnotationPresent(Repository.class)).isTrue();
        assertThat(InventoryRepository.class.isAnnotationPresent(Repository.class)).isTrue();
        assertThat(PromoCodeRepository.class.isAnnotationPresent(Repository.class)).isTrue();
        assertThat(OrderRepository.class.isAnnotationPresent(Repository.class)).isTrue();

        assertThat(ProductEntity.class.isAnnotationPresent(Immutable.class)).isTrue();
        assertThat(PromoCodeEntity.class.isAnnotationPresent(Immutable.class)).isTrue();

        assertThat(OrderTotals.class.isRecord()).isTrue();
        assertThat(OrderTotals.class.isAnnotationPresent(Embeddable.class)).isTrue();
        assertThat(ProductCatalogProjection.class.isRecord()).isTrue();

        for (Class<?> entityType : List.of(
                ProductEntity.class,
                InventoryItemEntity.class,
                PromoCodeEntity.class,
                OrderEntity.class,
                OrderItemEntity.class)) {
            List<String> publicSetters = Arrays.stream(entityType.getMethods())
                    .map(Method::getName)
                    .filter(name -> name.startsWith("set"))
                    .toList();
            assertThat(publicSetters)
                    .as("%s should expose zero public setter methods", entityType.getSimpleName())
                    .isEmpty();
        }
    }

    @Test
    void persistsAndQueriesProductInventoryPromoOrderTotalsAndRecordProjections() {
        Instant now = Instant.parse("2026-01-10T10:00:00Z");

        ProductEntity activeProduct = new ProductEntity(
                UUID.randomUUID().toString(),
                "SKU-SLICE-001",
                "Slice Test Keyboard",
                "GAMING",
                "Portable JPA slice product",
                new BigDecimal("149.99"),
                new BigDecimal("0.950"),
                950,
                true,
                ProductStatus.ACTIVE,
                List.of(),
                now);
        ProductEntity secondaryFeatured = new ProductEntity(
                UUID.randomUUID().toString(),
                "SKU-SLICE-002",
                "Slice Test Mouse",
                "GAMING",
                "Featured product without inventory row",
                new BigDecimal("79.99"),
                new BigDecimal("0.120"),
                800,
                true,
                ProductStatus.ACTIVE,
                List.of(),
                now);
        ProductEntity discontinuedProduct = new ProductEntity(
                UUID.randomUUID().toString(),
                "SKU-SLICE-DISC",
                "Legacy Keyboard",
                "GAMING",
                "Discontinued model",
                new BigDecimal("99.99"),
                new BigDecimal("1.100"),
                200,
                false,
                ProductStatus.DISCONTINUED,
                List.of("SKU-SLICE-001"),
                now);
        productRepository.saveAllAndFlush(List.of(activeProduct, secondaryFeatured, discontinuedProduct));

        InventoryItemEntity stockItem = new InventoryItemEntity(
                UUID.randomUUID().toString(),
                "SKU-SLICE-001",
                42,
                3,
                10,
                "WH-EAST",
                now);
        inventoryRepository.saveAndFlush(stockItem);

        PromoCodeEntity promo = new PromoCodeEntity(
                UUID.randomUUID().toString(),
                "SLICE15",
                "15% slice test coupon",
                new BigDecimal("15.00"),
                new BigDecimal("0.00"),
                new BigDecimal("100.00"),
                true,
                now.minusSeconds(3_600),
                now.plusSeconds(86_400),
                100,
                0);
        promoCodeRepository.saveAndFlush(promo);

        OrderTotals totals = new OrderTotals(
                new BigDecimal("149.99"),
                new BigDecimal("22.50"),
                new BigDecimal("10.20"),
                new BigDecimal("0.00"),
                new BigDecimal("137.69"));
        OrderEntity order = new OrderEntity(
                "ORD-SLICE-001",
                "CUST-SLICE-01",
                CustomerTier.VIP,
                OrderStatus.EXPEDITED_VIP,
                true,
                "slice-idem-001",
                "SLICE15",
                totals,
                254,
                null,
                now);
        order.addItem(new OrderItemEntity(
                UUID.randomUUID().toString(),
                "SKU-SLICE-001",
                "Slice Test Keyboard",
                1,
                new BigDecimal("149.99"),
                new BigDecimal("149.99")));
        orderRepository.saveAndFlush(order);

        entityManager.clear();

        List<ProductCatalogProjection> featuredProjections =
                productRepository.findFeaturedCatalogProjections(ProductStatus.ACTIVE);
        assertThat(featuredProjections).hasSize(2);
        assertThat(featuredProjections.getFirst().sku()).isEqualTo("SKU-SLICE-001");
        assertThat(featuredProjections.getFirst().availableQuantity()).isEqualTo(42);
        assertThat(featuredProjections.getFirst().featured()).isTrue();
        assertThat(featuredProjections.get(1).sku()).isEqualTo("SKU-SLICE-002");
        assertThat(featuredProjections.get(1).availableQuantity()).isZero();

        ProductEntity loadedDiscontinued = productRepository.findBySku("SKU-SLICE-DISC").orElseThrow();
        assertThat(loadedDiscontinued.getReplacementSkus()).containsExactly("SKU-SLICE-001");
        assertThat(promoCodeRepository.findByCodeIgnoreCase("slice15")).isPresent();

        OrderEntity loadedOrder = orderRepository.findWithItemsById("ORD-SLICE-001").orElseThrow();
        assertThat(loadedOrder.getTotals()).isEqualTo(totals);
        assertThat(loadedOrder.getGrandTotal()).isEqualByComparingTo("137.69");
        assertThat(loadedOrder.getItems()).hasSize(1);
        assertThat(loadedOrder.getItems().getFirst().getSku()).isEqualTo("SKU-SLICE-001");
        assertThat(orderRepository.findByIdempotencyKey("slice-idem-001")).isPresent();
    }

    @Test
    void enforcesVersionOptimisticLockingOnInventoryItemEntity() {
        Instant now = Instant.parse("2026-01-10T10:00:00Z");
        InventoryItemEntity initial = new InventoryItemEntity(
                UUID.randomUUID().toString(),
                "SKU-LOCK-001",
                20,
                0,
                5,
                "WH-EAST",
                now);
        inventoryRepository.saveAndFlush(initial);
        entityManager.clear();

        InventoryItemEntity readerOne = inventoryRepository.findBySku("SKU-LOCK-001").orElseThrow();
        entityManager.detach(readerOne);

        InventoryItemEntity readerTwo = inventoryRepository.findBySku("SKU-LOCK-001").orElseThrow();
        entityManager.detach(readerTwo);

        readerOne.reserveUpTo(4, false, now.plusSeconds(5));
        InventoryItemEntity committed = inventoryRepository.saveAndFlush(readerOne);
        assertThat(committed.getVersion()).isGreaterThan(readerTwo.getVersion());

        readerTwo.reserveUpTo(3, false, now.plusSeconds(10));
        assertThatThrownBy(() -> inventoryRepository.saveAndFlush(readerTwo))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }
}
