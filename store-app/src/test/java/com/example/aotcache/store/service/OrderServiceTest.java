package com.example.aotcache.store.service;

import static com.example.aotcache.contract.CustomerTier.PLATINUM;
import static com.example.aotcache.contract.CustomerTier.STANDARD;
import static com.example.aotcache.contract.CustomerTier.VIP;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_IDEMPOTENT_REPLAY;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_VALIDATION_ERROR;
import static com.example.aotcache.contract.OrderStatus.CONFIRMED;
import static com.example.aotcache.contract.OrderStatus.EXPEDITED_VIP;
import static com.example.aotcache.store.domain.ProductStatus.ACTIVE;
import static com.example.aotcache.store.domain.ProductStatus.DISCONTINUED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
import com.example.aotcache.store.domain.OrderTotals;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import com.example.aotcache.store.web.BranchBusinessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-06-15T16:00:00Z");

    private OrderRepository orderRepository;
    private ProductRepository productRepository;
    private InventoryRepository inventoryRepository;
    private PromoCodeRepository promoCodeRepository;
    private OrderService orderService;

    private ProductEntity fiftyDollarProduct;
    private InventoryItemEntity fiftyDollarInventory;

    @BeforeEach
    void setUp() {
        orderRepository = mock(OrderRepository.class);
        productRepository = mock(ProductRepository.class);
        inventoryRepository = mock(InventoryRepository.class);
        promoCodeRepository = mock(PromoCodeRepository.class);

        when(inventoryRepository.saveAndFlush(any(InventoryItemEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(orderRepository.saveAndFlush(any(OrderEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        orderService = new OrderService(
                orderRepository,
                productRepository,
                inventoryRepository,
                promoCodeRepository,
                ContractJson.mapper(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        fiftyDollarProduct = new ProductEntity(
                "prod-1",
                "SKU-FIFTY",
                "Precision Mouse",
                "GAMING",
                "Gaming mouse",
                new BigDecimal("50.00"),
                new BigDecimal("0.200"),
                900,
                true,
                ACTIVE,
                List.of(),
                FIXED_NOW);

        fiftyDollarInventory = new InventoryItemEntity(
                "inv-1",
                "SKU-FIFTY",
                25,
                0,
                5,
                "WH-EAST",
                FIXED_NOW.minusSeconds(60));

        when(productRepository.findBySkuIn(List.of("SKU-FIFTY"))).thenReturn(List.of(fiftyDollarProduct));
        when(inventoryRepository.findBySku("SKU-FIFTY")).thenReturn(Optional.of(fiftyDollarInventory));
    }

    @Test
    void oversizedCustomerIdIsRejectedBeforePersistence() {
        var request = new CreateOrderRequest("c".repeat(65), STANDARD, null, "tok_valid", false,
                List.of(new OrderItemRequest("SKU-FIFTY", 1)));

        assertThatThrownBy(() -> orderService.createOrder(request, "idem-long-customer"))
                .isInstanceOf(BranchBusinessException.class)
                .satisfies(ex -> assertThat(((BranchBusinessException) ex).getBranch()).isEqualTo(ORDER_VALIDATION_ERROR));
        verify(orderRepository, never()).saveAndFlush(any());
        verify(inventoryRepository, never()).saveAndFlush(any());
    }

    @Test
    void oversizedOrderAmountIsRejectedBeforePersistence() {
        var request = new CreateOrderRequest("customer", STANDARD, null, "tok_valid", false,
                List.of(new OrderItemRequest("SKU-FIFTY", Integer.MAX_VALUE)));

        assertThatThrownBy(() -> orderService.createOrder(request, "idem-large-total"))
                .isInstanceOf(BranchBusinessException.class)
                .satisfies(ex -> assertThat(((BranchBusinessException) ex).getBranch()).isEqualTo(ORDER_VALIDATION_ERROR));
        verify(orderRepository, never()).saveAndFlush(any());
        verify(inventoryRepository, never()).saveAndFlush(any());
    }

    @Test
    void oversizedLoyaltyPointsAreRejectedBeforePersistence() {
        var request = new CreateOrderRequest("customer", PLATINUM, null, "tok_valid", true,
                List.of(new OrderItemRequest("SKU-FIFTY", 20_000_000)));

        assertThatThrownBy(() -> orderService.createOrder(request, "idem-large-points"))
                .isInstanceOf(BranchBusinessException.class)
                .satisfies(ex -> assertThat(((BranchBusinessException) ex).getBranch()).isEqualTo(ORDER_VALIDATION_ERROR));
        verify(orderRepository, never()).saveAndFlush(any());
        verify(inventoryRepository, never()).saveAndFlush(any());
    }

    @Test
    void createStandardOrderDeductsStockAndComputesShippingTaxAndPoints() {
        var request = new CreateOrderRequest(
                "cust-std-1",
                STANDARD,
                null,
                "tok_visa_valid_1234",
                false,
                List.of(new OrderItemRequest("SKU-FIFTY", 1)));

        var result = orderService.createOrder(request, "idem-new-1");

        assertThat(result.branch()).isEqualTo(ORDER_CREATED_STANDARD);
        var body = result.body();
        assertThat(body.orderId()).startsWith("ORD-");
        assertThat(body.idempotencyKey()).isEqualTo("idem-new-1");
        assertThat(body.idempotentReplay()).isFalse();
        assertThat(body.status()).isEqualTo(CONFIRMED);
        assertThat(body.expedited()).isFalse();
        assertThat(body.subtotal()).isEqualByComparingTo("50.00");
        assertThat(body.discountTotal()).isEqualByComparingTo("0.00");
        assertThat(body.shippingFee()).isEqualByComparingTo("7.99");
        assertThat(body.taxAmount()).isEqualByComparingTo("4.00");
        assertThat(body.grandTotal()).isEqualByComparingTo("61.99");
        assertThat(body.loyaltyPointsEarned()).isEqualTo(50);

        assertThat(fiftyDollarInventory.getAvailableQuantity()).isEqualTo(24);
        verify(orderRepository).saveAndFlush(any(OrderEntity.class));
    }

    @Test
    void createExpeditedVipOrderAppliesLoyaltyDiscountFreeShippingAndMultiplierPoints() {
        var request = new CreateOrderRequest(
                "cust-plat-1",
                PLATINUM,
                null,
                "tok_amex_valid_9999",
                true,
                List.of(new OrderItemRequest("SKU-FIFTY", 2)));

        var result = orderService.createOrder(request, "idem-vip-1");

        assertThat(result.branch()).isEqualTo(ORDER_CREATED_EXPEDITED_VIP);
        var body = result.body();
        assertThat(body.status()).isEqualTo(EXPEDITED_VIP);
        assertThat(body.expedited()).isTrue();
        assertThat(body.subtotal()).isEqualByComparingTo("100.00");
        assertThat(body.discountTotal()).isEqualByComparingTo("15.00");
        assertThat(body.shippingFee()).isEqualByComparingTo("0.00");
        assertThat(body.taxAmount()).isEqualByComparingTo("6.80");
        assertThat(body.grandTotal()).isEqualByComparingTo("91.80");
        assertThat(body.loyaltyPointsEarned()).isEqualTo(255);
    }

    @Test
    void idempotentReplayDeserializesCachedJsonSnapshotWithoutMutatingInventory() throws Exception {
        var snapshot = new OrderResponse(
                "ORD-CACHED-1",
                "idem-cached-1",
                false,
                "cust-std-1",
                STANDARD,
                CONFIRMED,
                false,
                50,
                List.of(new OrderLineResponse(
                        "SKU-FIFTY",
                        "Precision Mouse",
                        1,
                        new BigDecimal("50.00"),
                        new BigDecimal("50.00"))),
                new BigDecimal("50.00"),
                new BigDecimal("0.00"),
                new BigDecimal("7.99"),
                new BigDecimal("4.00"),
                new BigDecimal("61.99"),
                FIXED_NOW.minusSeconds(120));
        var cachedJson = ContractJson.mapper().writeValueAsString(snapshot);

        var persisted = new OrderEntity(
                "ORD-CACHED-1",
                "cust-std-1",
                com.example.aotcache.store.domain.CustomerTier.STANDARD,
                com.example.aotcache.store.domain.OrderStatus.CONFIRMED,
                false,
                "idem-cached-1",
                null,
                new OrderTotals(
                        new BigDecimal("50.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("4.00"),
                        new BigDecimal("7.99"),
                        new BigDecimal("61.99")),
                50,
                cachedJson,
                FIXED_NOW.minusSeconds(120));

        when(orderRepository.findByIdempotencyKey("idem-cached-1")).thenReturn(Optional.of(persisted));

        var replay = orderService.createOrder(
                new CreateOrderRequest(
                        "cust-std-1",
                        STANDARD,
                        null,
                        "tok_visa_valid_1234",
                        false,
                        List.of(new OrderItemRequest("SKU-FIFTY", 1))),
                "idem-cached-1");

        assertThat(replay.branch()).isEqualTo(ORDER_IDEMPOTENT_REPLAY);
        assertThat(replay.body().orderId()).isEqualTo("ORD-CACHED-1");
        assertThat(replay.body().idempotentReplay()).isTrue();
        assertThat(replay.body().grandTotal()).isEqualByComparingTo("61.99");
        assertThat(fiftyDollarInventory.getAvailableQuantity()).isEqualTo(25);
        verify(inventoryRepository, never()).saveAndFlush(any());
        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void idempotentReplayFallsBackToEntityMappingWhenCachedJsonSnapshotIsAbsent() {
        var persisted = new OrderEntity(
                "ORD-EXISTING-1",
                "cust-std-1",
                com.example.aotcache.store.domain.CustomerTier.STANDARD,
                com.example.aotcache.store.domain.OrderStatus.CONFIRMED,
                false,
                "idem-existing-1",
                null,
                new OrderTotals(
                        new BigDecimal("50.00"),
                        new BigDecimal("0.00"),
                        new BigDecimal("4.00"),
                        new BigDecimal("7.99"),
                        new BigDecimal("61.99")),
                50,
                null,
                FIXED_NOW.minusSeconds(120));
        persisted.addItem(new OrderItemEntity(
                "line-1",
                "SKU-FIFTY",
                "Precision Mouse",
                1,
                new BigDecimal("50.00"),
                new BigDecimal("50.00")));

        when(orderRepository.findByIdempotencyKey("idem-existing-1")).thenReturn(Optional.of(persisted));

        var replay = orderService.createOrder(
                new CreateOrderRequest(
                        "cust-std-1",
                        STANDARD,
                        null,
                        "tok_visa_valid_1234",
                        false,
                        List.of(new OrderItemRequest("SKU-FIFTY", 1))),
                "idem-existing-1");

        assertThat(replay.branch()).isEqualTo(ORDER_IDEMPOTENT_REPLAY);
        assertThat(replay.body().orderId()).isEqualTo("ORD-EXISTING-1");
        assertThat(replay.body().idempotentReplay()).isTrue();
        verify(inventoryRepository, never()).saveAndFlush(any());
        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void responseSerializationFailurePreventsOrderAndInventoryWrites() throws Exception {
        var mapper = mock(ObjectMapper.class);
        when(mapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("serialization failed") {});
        var service = new OrderService(orderRepository, productRepository, inventoryRepository,
                promoCodeRepository, mapper, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        var request = new CreateOrderRequest("cust-1", STANDARD, null, "tok_valid_1", false,
                List.of(new OrderItemRequest("SKU-FIFTY", 1)));

        assertThatThrownBy(() -> service.createOrder(request, "idem-serialization"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("serialize order response");
        verify(orderRepository, never()).saveAndFlush(any());
        verify(inventoryRepository, never()).saveAndFlush(any());
        assertThat(fiftyDollarInventory.getAvailableQuantity()).isEqualTo(25);
    }

    @Test
    void createOrderReservesStockInDeterministicAscendingSkuOrderAndAggregatesDuplicateSkuLines() {
        var alphaProduct = new ProductEntity(
                "prod-alpha",
                "SKU-ALPHA",
                "Alpha Cable",
                "ACCESSORIES",
                "Alpha cable",
                new BigDecimal("20.00"),
                new BigDecimal("0.100"),
                800,
                false,
                ACTIVE,
                List.of(),
                FIXED_NOW);
        var zuluProduct = new ProductEntity(
                "prod-zulu",
                "SKU-ZULU",
                "Zulu Stand",
                "HOME_OFFICE",
                "Zulu stand",
                new BigDecimal("30.00"),
                new BigDecimal("0.400"),
                750,
                false,
                ACTIVE,
                List.of(),
                FIXED_NOW);
        var alphaInventory = new InventoryItemEntity(
                "inv-alpha",
                "SKU-ALPHA",
                10,
                0,
                2,
                "WH-EAST",
                FIXED_NOW.minusSeconds(60));
        var zuluInventory = new InventoryItemEntity(
                "inv-zulu",
                "SKU-ZULU",
                10,
                0,
                2,
                "WH-WEST",
                FIXED_NOW.minusSeconds(60));

        when(productRepository.findBySkuIn(List.of("SKU-ZULU", "SKU-ALPHA")))
                .thenReturn(List.of(zuluProduct, alphaProduct));
        when(inventoryRepository.findBySku("SKU-ALPHA")).thenReturn(Optional.of(alphaInventory));
        when(inventoryRepository.findBySku("SKU-ZULU")).thenReturn(Optional.of(zuluInventory));

        var request = new CreateOrderRequest(
                "cust-order-sort-1",
                STANDARD,
                null,
                "tok_visa_valid_5555",
                false,
                List.of(
                        new OrderItemRequest("SKU-ZULU", 2),
                        new OrderItemRequest("SKU-ALPHA", 3),
                        new OrderItemRequest("SKU-ZULU", 1)));

        var result = orderService.createOrder(request, "idem-sorted-sku-1");

        assertThat(result.branch()).isEqualTo(ORDER_CREATED_STANDARD);
        assertThat(alphaInventory.getAvailableQuantity()).isEqualTo(7);
        assertThat(zuluInventory.getAvailableQuantity()).isEqualTo(7);

        var orderVerifier = inOrder(inventoryRepository);
        orderVerifier.verify(inventoryRepository).findBySku("SKU-ALPHA");
        orderVerifier.verify(inventoryRepository).saveAndFlush(alphaInventory);
        orderVerifier.verify(inventoryRepository).findBySku("SKU-ZULU");
        orderVerifier.verify(inventoryRepository).saveAndFlush(zuluInventory);
    }

    @Test
    void createOrderEmitsInsufficientStockBranchWhenInventoryFallsShort() {
        var request = new CreateOrderRequest(
                "cust-oos-1",
                STANDARD,
                null,
                "tok_visa_valid_1234",
                false,
                List.of(new OrderItemRequest("SKU-FIFTY", 50)));

        assertThatThrownBy(() -> orderService.createOrder(request, "idem-oos-1"))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(ORDER_REJECTED_INSUFFICIENT_STOCK);
                    assertThat(ex.getErrorCode()).isEqualTo("INSUFFICIENT_STOCK");
                    assertThat(ex.getDetails())
                            .containsEntry("sku", "SKU-FIFTY")
                            .containsEntry("requestedQuantity", "50")
                            .containsEntry("availableQuantity", "25");
                });
        assertThat(fiftyDollarInventory.getAvailableQuantity()).isEqualTo(25);
        verify(orderRepository).saveAndFlush(any());
    }

    @Test
    void createOrderRejectsInvalidPaymentTokenWithOrderValidationError() {
        assertThatThrownBy(() -> orderService.createOrder(
                new CreateOrderRequest(
                        "cust-1",
                        STANDARD,
                        null,
                        "bad_token",
                        false,
                        List.of(new OrderItemRequest("SKU-FIFTY", 1))),
                null))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(ORDER_VALIDATION_ERROR);
                    assertThat(ex.getErrorCode()).isEqualTo("INVALID_PAYMENT_TOKEN");
                });
    }

    @Test
    void createOrderRejectsUnknownSkuWithOrderValidationError() {
        when(productRepository.findBySkuIn(List.of("SKU-UNKNOWN"))).thenReturn(List.of());

        assertThatThrownBy(() -> orderService.createOrder(
                new CreateOrderRequest(
                        "cust-1",
                        STANDARD,
                        null,
                        "tok_live_valid_1",
                        false,
                        List.of(new OrderItemRequest("SKU-UNKNOWN", 1))),
                null))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(ORDER_VALIDATION_ERROR);
                    assertThat(ex.getErrorCode()).isEqualTo("INVALID_SKU");
                });
    }

    @Test
    void createOrderRejectsDiscontinuedSkuWithOrderValidationError() {
        var discontinued = new ProductEntity(
                "prod-disc",
                "SKU-DISC",
                "Old Dock",
                "ACCESSORIES",
                "Discontinued",
                new BigDecimal("40.00"),
                new BigDecimal("0.300"),
                150,
                false,
                DISCONTINUED,
                List.of("SKU-FIFTY"),
                FIXED_NOW);
        when(productRepository.findBySkuIn(List.of("SKU-DISC"))).thenReturn(List.of(discontinued));

        assertThatThrownBy(() -> orderService.createOrder(
                new CreateOrderRequest(
                        "cust-1",
                        STANDARD,
                        null,
                        "tok_live_valid_1",
                        false,
                        List.of(new OrderItemRequest("SKU-DISC", 1))),
                null))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(ORDER_VALIDATION_ERROR);
                    assertThat(ex.getErrorCode()).isEqualTo("DISCONTINUED_SKU");
                });
    }

    @Test
    void createOrderRejectsExpiredPromoCodeWithOrderValidationError() {
        var expiredPromo = new PromoCodeEntity(
                "promo-exp",
                "EXPIRED99",
                "Expired",
                new BigDecimal("10.00"),
                new BigDecimal("0.00"),
                new BigDecimal("10.00"),
                true,
                Instant.parse("2023-01-01T00:00:00Z"),
                Instant.parse("2023-12-31T23:59:59Z"),
                100,
                1);
        when(promoCodeRepository.findByCodeIgnoreCase("EXPIRED99")).thenReturn(Optional.of(expiredPromo));

        assertThatThrownBy(() -> orderService.createOrder(
                new CreateOrderRequest(
                        "cust-1",
                        STANDARD,
                        "EXPIRED99",
                        "tok_live_valid_1",
                        false,
                        List.of(new OrderItemRequest("SKU-FIFTY", 1))),
                null))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex ->
                        assertThat(ex.getBranch()).isEqualTo(ORDER_VALIDATION_ERROR));
    }

    @Test
    void createOrderRejectsBlankIdempotencyKeyWithOrderValidationError() {
        assertThatThrownBy(() -> orderService.createOrder(
                new CreateOrderRequest(
                        "cust-1",
                        STANDARD,
                        null,
                        "tok_live_valid_1",
                        false,
                        List.of(new OrderItemRequest("SKU-FIFTY", 1))),
                "   "))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(ORDER_VALIDATION_ERROR);
                    assertThat(ex.getErrorCode()).isEqualTo("INVALID_IDEMPOTENCY_KEY");
                });
    }

    @Test
    void createOrderRejectsOversizedIdempotencyKeyWithOrderValidationError() {
        assertThatThrownBy(() -> orderService.createOrder(
                new CreateOrderRequest(
                        "cust-1",
                        STANDARD,
                        null,
                        "tok_live_valid_1",
                        false,
                        List.of(new OrderItemRequest("SKU-FIFTY", 1))),
                "k".repeat(129)))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(ORDER_VALIDATION_ERROR);
                    assertThat(ex.getErrorCode()).isEqualTo("INVALID_IDEMPOTENCY_KEY");
                });
    }

    @Test
    void findOrderByIdReturnsEmptyForUnknownOrderId() {
        when(orderRepository.findWithItemsById("ORD-MISSING")).thenReturn(Optional.empty());

        assertThat(orderService.findOrderById("ORD-MISSING")).isEmpty();
    }

    @Test
    void findOrderByIdReturnsEmptyForBlankOrderId() {
        assertThat(orderService.findOrderById("   ")).isEmpty();
    }

    @Test
    void findOrderByIdReturnsEmptyForNullOrderId() {
        assertThat(orderService.findOrderById(null)).isEmpty();
    }

    @Test
    void findOrderByIdMapsPersistedOrderEntityToResponse() {
        var foundEntity = new OrderEntity(
                "ORD-FOUND-1",
                "cust-1",
                com.example.aotcache.store.domain.CustomerTier.VIP,
                com.example.aotcache.store.domain.OrderStatus.EXPEDITED_VIP,
                true,
                "idem-found-1",
                null,
                new OrderTotals(
                        new BigDecimal("50.00"),
                        new BigDecimal("5.00"),
                        new BigDecimal("3.60"),
                        new BigDecimal("0.00"),
                        new BigDecimal("48.60")),
                90,
                null,
                FIXED_NOW);
        foundEntity.addItem(new OrderItemEntity(
                "line-found-1",
                "SKU-FIFTY",
                "Precision Mouse",
                1,
                new BigDecimal("50.00"),
                new BigDecimal("50.00")));
        when(orderRepository.findWithItemsById("ORD-FOUND-1")).thenReturn(Optional.of(foundEntity));

        var foundResult = orderService.findOrderById("ORD-FOUND-1");

        assertThat(foundResult).isPresent();
        assertThat(foundResult.orElseThrow().orderId()).isEqualTo("ORD-FOUND-1");
        assertThat(foundResult.orElseThrow().customerTier()).isEqualTo(VIP);
        assertThat(foundResult.orElseThrow().status()).isEqualTo(EXPEDITED_VIP);
    }
}
