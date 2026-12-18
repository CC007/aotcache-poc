package com.example.aotcache.store.service;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.OrderEntity;
import com.example.aotcache.store.domain.OrderItemEntity;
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
import java.util.Objects;
import java.util.Optional;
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
    private static final int MAX_CACHED_PAYLOAD_LENGTH = 4096;
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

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
            PromoCodeRepository promoCodeRepository) {
        this(
                orderRepository,
                productRepository,
                inventoryRepository,
                promoCodeRepository,
                ContractJson.mapper(),
                Clock.systemUTC());
    }

    public OrderService(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            ObjectMapper objectMapper,
            Clock clock) {
        this.orderRepository = Objects.requireNonNull(orderRepository, "orderRepository");
        this.productRepository = Objects.requireNonNull(productRepository, "productRepository");
        this.inventoryRepository = Objects.requireNonNull(inventoryRepository, "inventoryRepository");
        this.promoCodeRepository = Objects.requireNonNull(promoCodeRepository, "promoCodeRepository");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Transactional
    public BranchResult<OrderResponse> createOrder(CreateOrderRequest request, String rawIdempotencyKey) {
        String idempotencyKey = normalizeOptional(rawIdempotencyKey);
        if (idempotencyKey != null && idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw validationError(
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters",
                    Map.of("idempotencyKey", idempotencyKey));
        }

        // 1. Idempotent replay check before payload validation or mutating inventory
        if (idempotencyKey != null) {
            OrderEntity existing = orderRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
            if (existing != null) {
                OrderResponse replayResponse = resolveReplayResponse(existing);
                return BranchResult.of(ExecutionBranch.ORDER_IDEMPOTENT_REPLAY, replayResponse);
            }
        }

        ValidatedOrderInput validated = validateOrderRequest(request);

        Instant now = Instant.now(clock);

        // Load and validate referenced catalog products
        Map<String, ProductEntity> productsBySku = productRepository.findBySkuIn(validated.distinctSkus()).stream()
                .collect(Collectors.toMap(ProductEntity::getSku, Function.identity(), (a, b) -> a));

        for (String sku : validated.distinctSkus()) {
            ProductEntity product = productsBySku.get(sku);
            if (product == null) {
                throw validationError(
                        "INVALID_SKU",
                        "Order references unknown product SKU '" + sku + "'",
                        Map.of("sku", sku));
            }
            if (product.getStatus() == ProductStatus.DISCONTINUED) {
                throw validationError(
                        "DISCONTINUED_SKU",
                        "Discontinued product SKU '" + sku + "' cannot be ordered",
                        Map.of("sku", sku));
            }
        }

        // Compute merchandise subtotal across all requested lines
        List<OrderLineResponse> lineResponses = new ArrayList<>(validated.lines().size());
        BigDecimal subtotal = PricingService.ZERO;
        int totalQuantity = 0;

        for (NormalizedOrderLine line : validated.lines()) {
            ProductEntity product = productsBySku.get(line.sku());
            BigDecimal unitPrice = scaleMoney(product.getUnitPrice());
            BigDecimal lineTotal = scaleMoney(unitPrice.multiply(BigDecimal.valueOf(line.quantity())));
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

        // Validate optional promo code before deducting stock
        PromoCodeEntity appliedPromo = null;
        if (validated.promoCode() != null) {
            appliedPromo = validatePromoForOrder(validated.promoCode(), subtotal, now);
        }

        // 2. Transactional line-by-line stock deduction & flush (rolls back all prior deductions on 409)
        for (NormalizedOrderLine line : validated.lines()) {
            InventoryItemEntity inventoryItem = inventoryRepository.findBySku(line.sku())
                    .orElseThrow(() -> insufficientStockException(line.sku(), line.quantity(), 0));

            int availableBefore = inventoryItem.getAvailableQuantity();
            if (availableBefore < line.quantity()) {
                throw insufficientStockException(line.sku(), line.quantity(), availableBefore);
            }

            inventoryItem.setAvailableQuantity(availableBefore - line.quantity());
            inventoryItem.setUpdatedAt(now);
            inventoryRepository.saveAndFlush(inventoryItem);
        }

        if (appliedPromo != null) {
            appliedPromo.setCurrentUses(appliedPromo.getCurrentUses() + 1);
            promoCodeRepository.save(appliedPromo);
        }

        // 3. Calculate discounts, shipping, tax, grand total, and loyalty points
        CustomerTier customerTier = validated.customerTier();
        boolean expedited = validated.expeditedShipping() || customerTier.isVipOrHigher();

        BigDecimal discountTotal = computeOrderDiscount(appliedPromo, customerTier, subtotal, totalQuantity);
        BigDecimal discountedSubtotal = scaleMoney(subtotal.subtract(discountTotal));
        BigDecimal shippingFee = computeOrderShippingFee(customerTier, validated.expeditedShipping(), discountedSubtotal);
        BigDecimal taxAmount = scaleMoney(discountedSubtotal.multiply(PricingService.TAX_RATE));
        BigDecimal grandTotal = scaleMoney(discountedSubtotal.add(shippingFee).add(taxAmount));
        int loyaltyPointsEarned = computeLoyaltyPoints(customerTier, expedited, discountedSubtotal);

        String orderId = "ORD-" + UUID.randomUUID();
        OrderStatus orderStatus = expedited ? OrderStatus.EXPEDITED_VIP : OrderStatus.CONFIRMED;

        OrderResponse createdResponse = new OrderResponse(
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

        String cachedPayload = serializeCachedPayload(createdResponse);

        OrderEntity orderEntity = new OrderEntity(
                orderId,
                validated.customerId(),
                customerTier,
                orderStatus,
                expedited,
                idempotencyKey,
                appliedPromo != null ? appliedPromo.getCode() : null,
                subtotal,
                discountTotal,
                taxAmount,
                shippingFee,
                grandTotal,
                loyaltyPointsEarned,
                cachedPayload,
                now);

        for (OrderLineResponse line : lineResponses) {
            orderEntity.addItem(new OrderItemEntity(
                    UUID.randomUUID().toString(),
                    line.sku(),
                    line.productName(),
                    line.quantity(),
                    line.unitPrice(),
                    line.lineTotal()));
        }

        orderRepository.saveAndFlush(orderEntity);

        ExecutionBranch branch = expedited
                ? ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP
                : ExecutionBranch.ORDER_CREATED_STANDARD;
        return BranchResult.of(branch, createdResponse);
    }

    @Transactional(readOnly = true)
    public Optional<BranchResult<OrderResponse>> findOrderById(String rawOrderId) {
        String orderId = normalizeOptional(rawOrderId);
        if (orderId == null) {
            return Optional.empty();
        }

        return orderRepository.findWithItemsById(orderId)
                .map(order -> {
                    OrderResponse response = toOrderResponse(order, false);
                    ExecutionBranch branch = order.isExpedited()
                            ? ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP
                            : ExecutionBranch.ORDER_CREATED_STANDARD;
                    return BranchResult.of(branch, response);
                });
    }

    private ValidatedOrderInput validateOrderRequest(CreateOrderRequest request) {
        if (request == null) {
            throw validationError("EMPTY_ORDER_PAYLOAD", "Order request payload must not be null", Map.of());
        }

        String customerId = normalizeOptional(request.customerId());
        if (customerId == null) {
            throw validationError(
                    "INVALID_CUSTOMER_ID",
                    "customerId must not be blank",
                    Map.of("field", "customerId"));
        }

        String paymentToken = normalizeOptional(request.paymentToken());
        if (!isValidPaymentToken(paymentToken)) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("field", "paymentToken");
            if (paymentToken != null) {
                details.put("paymentToken", paymentToken);
            }
            throw validationError(
                    "INVALID_PAYMENT_TOKEN",
                    "Payment token is missing or invalid",
                    details);
        }

        List<OrderItemRequest> items = request.items();
        if (items == null || items.isEmpty()) {
            throw validationError(
                    "EMPTY_ORDER_ITEMS",
                    "Order must contain at least one line item",
                    Map.of("field", "items"));
        }

        List<NormalizedOrderLine> normalizedLines = new ArrayList<>(items.size());
        List<String> distinctSkus = new ArrayList<>(items.size());

        for (int i = 0; i < items.size(); i++) {
            OrderItemRequest item = items.get(i);
            if (item == null) {
                throw validationError(
                        "INVALID_ORDER_ITEM",
                        "Order line item at index " + i + " must not be null",
                        Map.of("index", Integer.toString(i)));
            }
            String sku = normalizeOptional(item.sku());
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
            normalizedLines.add(new NormalizedOrderLine(sku, item.quantity()));
            if (!distinctSkus.contains(sku)) {
                distinctSkus.add(sku);
            }
        }

        CustomerTier tier = request.customerTier() != null
                ? request.customerTier()
                : CustomerTier.STANDARD;
        String promoCode = normalizeOptional(request.promoCode());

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
        String lower = paymentToken.toLowerCase(Locale.ROOT);
        for (String marker : REJECTED_PAYMENT_TOKEN_MARKERS) {
            if (lower.contains(marker)) {
                return false;
            }
        }
        return true;
    }

    private PromoCodeEntity validatePromoForOrder(String rawCode, BigDecimal subtotal, Instant now) {
        String upperCode = rawCode.toUpperCase(Locale.ROOT);
        PromoCodeEntity promo = promoCodeRepository.findByCodeIgnoreCase(upperCode)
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
            BigDecimal percentDiscount = PricingService.ZERO;
            if (promo.getDiscountPercent() != null && promo.getDiscountPercent().signum() > 0) {
                percentDiscount = scaleMoney(
                        subtotal.multiply(promo.getDiscountPercent()).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP));
            }
            BigDecimal flatDiscount = promo.getFlatDiscountAmount() != null
                    ? scaleMoney(promo.getFlatDiscountAmount())
                    : PricingService.ZERO;
            BigDecimal combined = scaleMoney(percentDiscount.add(flatDiscount));
            return combined.compareTo(subtotal) > 0 ? subtotal : combined;
        }

        if (totalQuantity >= PricingService.BULK_TIER_ONE_QUANTITY) {
            BigDecimal bulkRate = totalQuantity >= PricingService.BULK_TIER_TWO_QUANTITY
                    ? PricingService.BULK_TIER_TWO_RATE
                    : PricingService.BULK_TIER_ONE_RATE;
            return scaleMoney(subtotal.multiply(bulkRate));
        }

        if (tier.isVipOrHigher()) {
            BigDecimal tierRate = tier == CustomerTier.PLATINUM
                    ? PricingService.PLATINUM_DISCOUNT_RATE
                    : PricingService.VIP_DISCOUNT_RATE;
            return scaleMoney(subtotal.multiply(tierRate));
        }

        return PricingService.ZERO;
    }

    private static BigDecimal computeOrderShippingFee(
            CustomerTier tier,
            boolean expeditedShipping,
            BigDecimal discountedSubtotal) {
        if (tier.isVipOrHigher()) {
            return PricingService.ZERO;
        }
        if (expeditedShipping) {
            return EXPEDITED_SHIPPING_FEE;
        }
        if (discountedSubtotal.compareTo(PricingService.FREE_SHIPPING_THRESHOLD) >= 0) {
            return PricingService.ZERO;
        }
        return PricingService.STANDARD_SHIPPING_FEE;
    }

    private static int computeLoyaltyPoints(
            CustomerTier tier,
            boolean expedited,
            BigDecimal discountedSubtotal) {
        int baseDollars = Math.max(0, discountedSubtotal.setScale(0, RoundingMode.DOWN).intValue());
        if (!expedited) {
            return baseDollars;
        }
        int multiplier = tier == CustomerTier.PLATINUM ? 3 : 2;
        return Math.max(1, baseDollars) * multiplier;
    }

    private OrderResponse resolveReplayResponse(OrderEntity entity) {
        String cachedPayload = entity.getCachedResponsePayload();
        if (cachedPayload != null && !cachedPayload.isBlank()) {
            try {
                OrderResponse cached = objectMapper.readValue(cachedPayload, OrderResponse.class);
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
            String json = objectMapper.writeValueAsString(response);
            return json.length() <= MAX_CACHED_PAYLOAD_LENGTH ? json : null;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private static OrderResponse toOrderResponse(OrderEntity entity, boolean idempotentReplay) {
        List<OrderLineResponse> lines = entity.getItems().stream()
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
                entity.getCustomerTier(),
                entity.getStatus(),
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

    private static BranchBusinessException validationError(
            String errorCode,
            String message,
            Map<String, String> details) {
        return new BranchBusinessException(
                ExecutionBranch.ORDER_VALIDATION_ERROR,
                errorCode,
                message,
                details);
    }

    private static BranchBusinessException insufficientStockException(
            String sku,
            int requestedQuantity,
            int availableQuantity) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("sku", sku);
        details.put("requestedQuantity", Integer.toString(requestedQuantity));
        details.put("availableQuantity", Integer.toString(availableQuantity));
        return new BranchBusinessException(
                ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                "INSUFFICIENT_STOCK",
                "Insufficient stock for SKU '" + sku
                        + "' (requested " + requestedQuantity + ", available " + availableQuantity + ")",
                details);
    }

    private static BigDecimal scaleMoney(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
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
