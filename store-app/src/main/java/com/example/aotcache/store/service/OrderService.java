package com.example.aotcache.store.service;

import static com.example.aotcache.contract.CustomerTier.PLATINUM;
import static com.example.aotcache.contract.CustomerTier.STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_IDEMPOTENT_REPLAY;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_VALIDATION_ERROR;
import static com.example.aotcache.contract.OrderStatus.CONFIRMED;
import static com.example.aotcache.contract.OrderStatus.EXPEDITED_VIP;
import static com.example.aotcache.store.domain.ProductStatus.DISCONTINUED;
import static com.example.aotcache.store.service.NormalizedStrings.normalizeOptional;
import static com.example.aotcache.store.service.PricingService.BULK_TIER_ONE_QUANTITY;
import static com.example.aotcache.store.service.PricingService.BULK_TIER_ONE_RATE;
import static com.example.aotcache.store.service.PricingService.BULK_TIER_TWO_QUANTITY;
import static com.example.aotcache.store.service.PricingService.BULK_TIER_TWO_RATE;
import static com.example.aotcache.store.service.PricingService.FREE_SHIPPING_THRESHOLD;
import static com.example.aotcache.store.service.PricingService.PLATINUM_DISCOUNT_RATE;
import static com.example.aotcache.store.service.PricingService.STANDARD_SHIPPING_FEE;
import static com.example.aotcache.store.service.PricingService.TAX_RATE;
import static com.example.aotcache.store.service.PricingService.VIP_DISCOUNT_RATE;
import static com.example.aotcache.store.service.PricingService.ZERO;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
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
import com.example.aotcache.store.web.BranchResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional order checkout and retrieval service covering all 5 Orders {@link ExecutionBranch} paths
 * ({@code ORDER_CREATED_STANDARD}, {@code ORDER_CREATED_EXPEDITED_VIP}, {@code ORDER_IDEMPOTENT_REPLAY},
 * {@code ORDER_REJECTED_INSUFFICIENT_STOCK}, {@code ORDER_VALIDATION_ERROR}) plus {@code GET /api/orders/{orderId}}
 * found ({@code 200 OK}) and not-found ({@code 404 Not Found}) lookups.
 */
@Service
public class OrderService {

    public static final BigDecimal EXPEDITED_SHIPPING_FEE = new BigDecimal("14.99");
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final BigDecimal MAX_PERSISTED_MONEY = new BigDecimal("9999999999.99");

    private static final List<String> REJECTED_PAYMENT_TOKEN_MARKERS = List.of(
            "invalid",
            "bad",
            "declined",
            "expired",
            "fail",
            "reject");

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public OrderService(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            Clock clock) {
        this(
                orderRepository,
                productRepository,
                inventoryRepository,
                promoCodeRepository,
                ContractJson.mapper(),
                clock);
    }

    public OrderService(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            ObjectMapper objectMapper,
            Clock clock) {
        this.orderRepository = requireNonNull(orderRepository, "orderRepository");
        this.productRepository = requireNonNull(productRepository, "productRepository");
        this.inventoryRepository = requireNonNull(inventoryRepository, "inventoryRepository");
        this.promoCodeRepository = requireNonNull(promoCodeRepository, "promoCodeRepository");
        this.objectMapper = requireNonNull(objectMapper, "objectMapper");
        this.clock = requireNonNull(clock, "clock");
    }

    @Transactional
    public BranchResult<OrderResponse> createOrder(CreateOrderRequest request, String rawIdempotencyKey) {
        if (rawIdempotencyKey != null && rawIdempotencyKey.isBlank()) {
            throw validationError(
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key header must not be blank when provided",
                    Map.of("field", "Idempotency-Key"));
        }
        var idempotencyKey = normalizeOptional(rawIdempotencyKey).orElse(null);
        if (idempotencyKey != null && idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw validationError(
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters",
                    Map.of("idempotencyKey", idempotencyKey));
        }

        var validated = validateOrderRequest(request);

        // 1. Check Idempotency-Key before mutating stock; replay cached OrderResponse JSON snapshot if present
        if (idempotencyKey != null) {
            var existing = orderRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
            if (existing != null) {
                return BranchResult.of(ORDER_IDEMPOTENT_REPLAY, resolveReplayResponse(existing));
            }
        }

        var now = Instant.now(clock);

        // Load and validate referenced catalog products
        var productsBySku = productRepository.findBySkuIn(validated.distinctSkus()).stream()
                .collect(Collectors.toMap(ProductEntity::getSku, Function.identity(), (a, b) -> a));

        for (var sku : validated.distinctSkus()) {
            var product = productsBySku.get(sku);
            if (product == null) {
                throw validationError(
                        "INVALID_SKU",
                        "Order references unknown product SKU '" + sku + "'",
                        Map.of("sku", sku));
            }
            if (product.getStatus() == DISCONTINUED) {
                throw validationError(
                        "DISCONTINUED_SKU",
                        "Discontinued product SKU '" + sku + "' cannot be ordered",
                        Map.of("sku", sku));
            }
        }

        // Compute merchandise subtotal across all requested lines
        var lineResponses = new ArrayList<OrderLineResponse>(validated.lines().size());
        var subtotal = ZERO;
        var totalQuantity = 0;

        for (var line : validated.lines()) {
            var product = requireNonNull(productsBySku.get(line.sku()));
            var unitPrice = scaleMoney(product.getUnitPrice());
            var lineTotal = scaleMoney(unitPrice.multiply(BigDecimal.valueOf(line.quantity())));
            validateMoney(lineTotal);
            subtotal = subtotal.add(lineTotal);
            totalQuantity = Math.addExact(totalQuantity, line.quantity());
            lineResponses.add(new OrderLineResponse(
                    product.getSku(),
                    product.getName(),
                    line.quantity(),
                    unitPrice,
                    lineTotal));
        }
        subtotal = scaleMoney(subtotal);
        validateMoney(subtotal);

        // Validate optional promo code before deducting stock
        PromoCodeEntity appliedPromo = null;
        if (validated.promoCode() != null) {
            appliedPromo = validatePromoForOrder(validated.promoCode(), subtotal, now);
        }

        // 3. Calculate discounts, shipping, tax, grand total, and loyalty points
        var customerTier = validated.customerTier();
        var expedited = validated.expeditedShipping() || customerTier.isVipOrHigher();

        var discountTotal = computeOrderDiscount(appliedPromo, customerTier, subtotal, totalQuantity);
        var discountedSubtotal = scaleMoney(subtotal.subtract(discountTotal));
        var shippingFee = computeOrderShippingFee(customerTier, validated.expeditedShipping(), discountedSubtotal);
        var taxAmount = scaleMoney(discountedSubtotal.multiply(TAX_RATE));
        var grandTotal = scaleMoney(discountedSubtotal.add(shippingFee).add(taxAmount));
        validateMoney(discountTotal);
        validateMoney(taxAmount);
        validateMoney(shippingFee);
        validateMoney(grandTotal);
        var loyaltyPointsEarned = computeLoyaltyPoints(customerTier, expedited, discountedSubtotal);

        var orderId = "ORD-" + UUID.randomUUID();
        var orderStatus = expedited ? EXPEDITED_VIP : CONFIRMED;

        var createdResponse = new OrderResponse(
                orderId,
                idempotencyKey,
                false,
                validated.customerId(),
                customerTier,
                orderStatus,
                expedited,
                loyaltyPointsEarned,
                lineResponses,
                subtotal,
                discountTotal,
                shippingFee,
                taxAmount,
                grandTotal,
                now);

        var cachedPayload = serializeCachedPayload(createdResponse);

        var totals = new OrderTotals(
                subtotal,
                discountTotal,
                taxAmount,
                shippingFee,
                grandTotal);

        var orderEntity = new OrderEntity(
                orderId,
                validated.customerId(),
                toPersistenceCustomerTier(customerTier),
                toPersistenceOrderStatus(orderStatus),
                expedited,
                idempotencyKey,
                appliedPromo != null ? appliedPromo.getCode() : null,
                totals,
                loyaltyPointsEarned,
                cachedPayload,
                now);

        for (var line : lineResponses) {
            orderEntity.addItem(new OrderItemEntity(
                    UUID.randomUUID().toString(),
                    line.sku(),
                    line.productName(),
                    line.quantity(),
                    line.unitPrice(),
                    line.lineTotal()));
        }

        // Claim the unique key before stock mutations, so concurrent retries wait for this
        // transaction and cannot observe a stock failure ahead of an in-flight duplicate.
        orderRepository.saveAndFlush(orderEntity);

        var requestedQuantitiesBySku = new TreeMap<String, Integer>();
        for (var line : validated.lines()) {
            requestedQuantitiesBySku.merge(line.sku(), line.quantity(), Math::addExact);
        }
        for (var entry : requestedQuantitiesBySku.entrySet()) {
            var sku = entry.getKey();
            var requestedQty = entry.getValue();
            var inventoryItem = inventoryRepository.findBySku(sku)
                    .orElseThrow(() -> insufficientStockException(sku, requestedQty, 0));
            var availableBefore = inventoryItem.getAvailableQuantity();
            if (availableBefore < requestedQty) {
                throw insufficientStockException(sku, requestedQty, availableBefore);
            }
            inventoryItem.deductAvailableStock(requestedQty, now);
            inventoryRepository.saveAndFlush(inventoryItem);
        }

        var branch = expedited
                ? ORDER_CREATED_EXPEDITED_VIP
                : ORDER_CREATED_STANDARD;
        return BranchResult.of(branch, createdResponse);
    }

    @Transactional(readOnly = true)
    public Optional<BranchResult<OrderResponse>> findReplay(String rawIdempotencyKey) {
        return normalizeOptional(rawIdempotencyKey)
                .flatMap(orderRepository::findByIdempotencyKey)
                .map(order -> BranchResult.of(ORDER_IDEMPOTENT_REPLAY, resolveReplayResponse(order)));
    }

    @Transactional(readOnly = true)
    public Optional<OrderResponse> findOrderById(String rawOrderId) {
        var orderId = normalizeOptional(rawOrderId).orElse(null);
        if (orderId == null) {
            return Optional.empty();
        }

        return orderRepository.findWithItemsById(orderId)
                .map(order -> toOrderResponse(order, false));
    }

    private ValidatedOrderInput validateOrderRequest(CreateOrderRequest request) {
        if (request == null) {
            throw validationError("EMPTY_ORDER_PAYLOAD", "Order request payload must not be null", Map.of());
        }

        var customerId = normalizeOptional(request.customerId()).orElse(null);
        if (customerId == null) {
            throw validationError(
                    "INVALID_CUSTOMER_ID",
                    "customerId must not be blank",
                    Map.of("field", "customerId"));
        }

        if (customerId.length() > 64) {
            throw validationError("INVALID_CUSTOMER_ID", "customerId must not exceed 64 characters",
                    Map.of("field", "customerId"));
        }

        var paymentToken = normalizeOptional(request.paymentToken()).orElse(null);
        if (paymentToken == null || !isValidPaymentToken(paymentToken)) {
            var details = new LinkedHashMap<String, String>();
            details.put("field", "paymentToken");
            if (paymentToken != null) {
                details.put("paymentToken", paymentToken);
            }
            throw validationError(
                    "INVALID_PAYMENT_TOKEN",
                    "Payment token is missing or invalid",
                    details);
        }

        var items = request.items();
        if (items == null || items.isEmpty()) {
            throw validationError(
                    "EMPTY_ORDER_ITEMS",
                    "Order must contain at least one line item",
                    Map.of("field", "items"));
        }

        var normalizedLines = new ArrayList<NormalizedOrderLine>(items.size());
        var distinctSkus = new ArrayList<String>(items.size());
        var totalQuantity = 0;

        for (var i = 0; i < items.size(); i++) {
            var item = items.get(i);
            if (item == null) {
                throw validationError(
                        "INVALID_ORDER_ITEM",
                        "Order line item at index " + i + " must not be null",
                        Map.of("index", Integer.toString(i)));
            }
            var sku = normalizeOptional(item.sku()).orElse(null);
            if (sku == null) {
                throw validationError(
                        "INVALID_SKU",
                        "Order line item SKU must not be blank",
                        Map.of("index", Integer.toString(i)));
            }
            if (item.quantity() <= 0) {
                throw validationError(
                        "INVALID_QUANTITY",
                        "Order line item quantity must be positive for SKU '" + sku + "'",
                        Map.of(
                                "sku", sku,
                                "quantity", Integer.toString(item.quantity())));
            }
            if (item.quantity() > Integer.MAX_VALUE - totalQuantity) {
                throw validationError(
                        "INVALID_QUANTITY",
                        "Total order quantity exceeds the maximum supported value",
                        Map.of("field", "items"));
            }
            totalQuantity += item.quantity();
            normalizedLines.add(new NormalizedOrderLine(sku, item.quantity()));
            if (!distinctSkus.contains(sku)) {
                distinctSkus.add(sku);
            }
        }

        var tier = request.customerTier() != null
                ? request.customerTier()
                : STANDARD;
        var promoCode = normalizeOptional(request.promoCode()).orElse(null);

        return new ValidatedOrderInput(
                customerId,
                tier,
                promoCode,
                paymentToken,
                request.expeditedShipping(),
                normalizedLines,
                distinctSkus);
    }

    static boolean isValidPaymentToken(String paymentToken) {
        if (paymentToken == null || paymentToken.length() < 4) {
            return false;
        }
        var lower = paymentToken.toLowerCase(Locale.ROOT);
        for (var marker : REJECTED_PAYMENT_TOKEN_MARKERS) {
            if (lower.contains(marker)) {
                return false;
            }
        }
        return true;
    }

    private PromoCodeEntity validatePromoForOrder(String rawCode, BigDecimal subtotal, Instant now) {
        var upperCode = rawCode.toUpperCase(Locale.ROOT);
        var promo = promoCodeRepository.findByCodeIgnoreCase(upperCode)
                .orElseThrow(() -> validationError(
                        "INVALID_PROMO_CODE",
                        "Promo code '" + upperCode + "' is not recognized",
                        Map.of("promoCode", upperCode)));

        if (!promo.isActive() || now.isBefore(promo.getStartsAt()) || now.isAfter(promo.getExpiresAt())) {
            throw validationError(
                    "PROMO_INACTIVE_OR_EXPIRED",
                    "Promo code '" + promo.getCode() + "' is inactive or expired",
                    Map.of("promoCode", promo.getCode()));
        }

        if (promo.getMaxUses() != null && promo.getCurrentUses() >= promo.getMaxUses()) {
            throw validationError(
                    "PROMO_MAX_USES_EXCEEDED",
                    "Promo code '" + promo.getCode() + "' has reached its redemption limit",
                    Map.of("promoCode", promo.getCode()));
        }

        if (subtotal.compareTo(promo.getMinimumSpend()) < 0) {
            throw validationError(
                    "PROMO_MIN_SPEND_NOT_MET",
                    "Order subtotal $" + subtotal.toPlainString()
                            + " does not meet minimum spend $" + promo.getMinimumSpend().toPlainString()
                            + " for promo code '" + promo.getCode() + "'",
                    Map.of(
                            "promoCode", promo.getCode(),
                            "minimumSpend", promo.getMinimumSpend().toPlainString(),
                            "subtotal", subtotal.toPlainString()));
        }

        return promo;
    }

    private static BigDecimal computeOrderDiscount(
            PromoCodeEntity promo,
            CustomerTier tier,
            BigDecimal subtotal,
            int totalQuantity) {
        if (promo != null) {
            var percentDiscount = ZERO;
            if (promo.getDiscountPercent() != null && promo.getDiscountPercent().signum() > 0) {
                percentDiscount = scaleMoney(
                        subtotal.multiply(promo.getDiscountPercent()).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP));
            }
            var flatDiscount = promo.getFlatDiscountAmount() != null
                    ? scaleMoney(promo.getFlatDiscountAmount())
                    : ZERO;
            var combined = scaleMoney(percentDiscount.add(flatDiscount));
            return combined.compareTo(subtotal) > 0 ? subtotal : combined;
        }

        if (totalQuantity >= BULK_TIER_ONE_QUANTITY) {
            var bulkRate = totalQuantity >= BULK_TIER_TWO_QUANTITY
                    ? BULK_TIER_TWO_RATE
                    : BULK_TIER_ONE_RATE;
            return scaleMoney(subtotal.multiply(bulkRate));
        }

        if (tier.isVipOrHigher()) {
            var tierRate = tier == PLATINUM
                    ? PLATINUM_DISCOUNT_RATE
                    : VIP_DISCOUNT_RATE;
            return scaleMoney(subtotal.multiply(tierRate));
        }

        return ZERO;
    }

    private static BigDecimal computeOrderShippingFee(
            CustomerTier tier,
            boolean expeditedShipping,
            BigDecimal discountedSubtotal) {
        if (tier.isVipOrHigher()) {
            return ZERO;
        }
        if (expeditedShipping) {
            return EXPEDITED_SHIPPING_FEE;
        }
        if (discountedSubtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0) {
            return ZERO;
        }
        return STANDARD_SHIPPING_FEE;
    }

    private static int computeLoyaltyPoints(
            CustomerTier tier,
            boolean expedited,
            BigDecimal discountedSubtotal) {
        var baseDollars = discountedSubtotal.setScale(0, RoundingMode.DOWN).toBigInteger();
        var points = expedited
                ? baseDollars.max(java.math.BigInteger.ONE).multiply(
                        java.math.BigInteger.valueOf(tier == PLATINUM ? 3 : 2))
                : baseDollars.max(java.math.BigInteger.ZERO);
        if (points.compareTo(java.math.BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
            throw validationError("ORDER_TOTAL_TOO_LARGE", "Order loyalty points exceed the supported range",
                    Map.of("field", "items"));
        }
        return points.intValue();
    }

    private OrderResponse resolveReplayResponse(OrderEntity entity) {
        var cachedPayload = entity.getCachedResponsePayload();
        if (cachedPayload != null && !cachedPayload.isBlank()) {
            try {
                var cached = objectMapper.readValue(cachedPayload, OrderResponse.class);
                return new OrderResponse(
                        cached.orderId(),
                        cached.idempotencyKey() != null ? cached.idempotencyKey() : entity.getIdempotencyKey(),
                        true,
                        cached.customerId(),
                        cached.customerTier(),
                        cached.status(),
                        cached.expedited(),
                        cached.loyaltyPointsEarned(),
                        cached.lines(),
                        cached.subtotal(),
                        cached.discountTotal(),
                        cached.shippingFee(),
                        cached.taxAmount(),
                        cached.grandTotal(),
                        cached.createdAt());
            } catch (JsonProcessingException ignored) {
                // Fall back cleanly to entity mapping if cached payload cannot be parsed
            }
        }
        return toOrderResponse(entity, true);
    }

    private String serializeCachedPayload(OrderResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize order response for replay", ex);
        }
    }

    private static OrderResponse toOrderResponse(OrderEntity entity, boolean idempotentReplay) {
        var lines = entity.getItems().stream()
                .map(item -> new OrderLineResponse(
                        item.getSku(),
                        item.getProductName(),
                        item.getQuantity(),
                        item.getUnitPrice(),
                        item.getLineTotal()))
                .toList();

        return new OrderResponse(
                entity.getId(),
                entity.getIdempotencyKey(),
                idempotentReplay,
                entity.getCustomerId(),
                toWireCustomerTier(entity.getCustomerTier()),
                toWireOrderStatus(entity.getStatus()),
                entity.isExpedited(),
                entity.getLoyaltyPointsEarned(),
                lines,
                entity.getSubtotal(),
                entity.getDiscountTotal(),
                entity.getShippingFee(),
                entity.getTaxAmount(),
                entity.getGrandTotal(),
                entity.getCreatedAt());
    }

    private static com.example.aotcache.store.domain.CustomerTier toPersistenceCustomerTier(CustomerTier tier) {
        return switch (tier) {
            case STANDARD -> com.example.aotcache.store.domain.CustomerTier.STANDARD;
            case VIP -> com.example.aotcache.store.domain.CustomerTier.VIP;
            case PLATINUM -> com.example.aotcache.store.domain.CustomerTier.PLATINUM;
        };
    }

    private static CustomerTier toWireCustomerTier(com.example.aotcache.store.domain.CustomerTier tier) {
        return switch (tier) {
            case STANDARD -> CustomerTier.STANDARD;
            case VIP -> CustomerTier.VIP;
            case PLATINUM -> CustomerTier.PLATINUM;
        };
    }

    private static com.example.aotcache.store.domain.OrderStatus toPersistenceOrderStatus(
            com.example.aotcache.contract.OrderStatus status) {
        return switch (status) {
            case CONFIRMED -> com.example.aotcache.store.domain.OrderStatus.CONFIRMED;
            case EXPEDITED_VIP -> com.example.aotcache.store.domain.OrderStatus.EXPEDITED_VIP;
            case REJECTED_OUT_OF_STOCK -> com.example.aotcache.store.domain.OrderStatus.REJECTED_OUT_OF_STOCK;
            case CANCELLED -> com.example.aotcache.store.domain.OrderStatus.CANCELLED;
        };
    }

    private static com.example.aotcache.contract.OrderStatus toWireOrderStatus(
            com.example.aotcache.store.domain.OrderStatus status) {
        return switch (status) {
            case CONFIRMED -> com.example.aotcache.contract.OrderStatus.CONFIRMED;
            case EXPEDITED_VIP -> com.example.aotcache.contract.OrderStatus.EXPEDITED_VIP;
            case REJECTED_OUT_OF_STOCK -> com.example.aotcache.contract.OrderStatus.REJECTED_OUT_OF_STOCK;
            case CANCELLED -> com.example.aotcache.contract.OrderStatus.CANCELLED;
        };
    }

    private static BranchBusinessException validationError(
            String errorCode,
            String message,
            Map<String, String> details) {
        return new BranchBusinessException(
                ORDER_VALIDATION_ERROR,
                errorCode,
                message,
                details);
    }

    private static BranchBusinessException insufficientStockException(
            String sku,
            int requestedQuantity,
            int availableQuantity) {
        var details = new LinkedHashMap<String, String>();
        details.put("sku", sku);
        details.put("requestedQuantity", Integer.toString(requestedQuantity));
        details.put("availableQuantity", Integer.toString(availableQuantity));
        return new BranchBusinessException(
                ORDER_REJECTED_INSUFFICIENT_STOCK,
                "INSUFFICIENT_STOCK",
                "Insufficient stock for SKU '" + sku
                        + "' (requested " + requestedQuantity + ", available " + availableQuantity + ")",
                details);
    }

    private static void validateMoney(BigDecimal value) {
        if (value.abs().compareTo(MAX_PERSISTED_MONEY) > 0) {
            throw validationError("ORDER_TOTAL_TOO_LARGE", "Order amount exceeds the supported range",
                    Map.of("field", "items"));
        }
    }

    private static BigDecimal scaleMoney(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private record NormalizedOrderLine(String sku, int quantity) {
    }

    private record ValidatedOrderInput(
            String customerId,
            CustomerTier customerTier,
            String promoCode,
            String paymentToken,
            boolean expeditedShipping,
            List<NormalizedOrderLine> lines,
            List<String> distinctSkus) {
    }
}
