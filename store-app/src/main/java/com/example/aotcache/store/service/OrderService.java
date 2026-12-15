package com.example.aotcache.store.service;

import com.example.aotcache.store.config.DatabaseWriteCoordinator;
import com.example.aotcache.store.contract.CreateOrderRequest;
import com.example.aotcache.store.contract.CreateOrderRequest.OrderItemRequest;
import com.example.aotcache.store.contract.CustomerTier;
import com.example.aotcache.store.contract.ExecutionBranch;
import com.example.aotcache.store.contract.OrderResponse;
import com.example.aotcache.store.contract.OrderResponse.OrderLineResponse;
import com.example.aotcache.store.persistence.InventoryEntity;
import com.example.aotcache.store.persistence.InventoryRepository;
import com.example.aotcache.store.persistence.OrderEntity;
import com.example.aotcache.store.persistence.OrderLineEntity;
import com.example.aotcache.store.persistence.OrderRepository;
import com.example.aotcache.store.persistence.ProductEntity;
import com.example.aotcache.store.persistence.ProductRepository;
import com.example.aotcache.store.persistence.PromoCodeEntity;
import com.example.aotcache.store.persistence.PromoCodeRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {

    private static final BigDecimal TAX_RATE = new BigDecimal("0.08");
    private static final BigDecimal STANDARD_SHIPPING = new BigDecimal("7.99");
    private static final BigDecimal EXPEDITED_SHIPPING = new BigDecimal("14.99");
    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("120.00");
    private static final BigDecimal VIP_DISCOUNT_RATE = new BigDecimal("0.12");
    private static final BigDecimal PLATINUM_DISCOUNT_RATE = new BigDecimal("0.18");

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final DatabaseWriteCoordinator writeCoordinator;
    private final TransactionTemplate transactionTemplate;

    public OrderService(
            OrderRepository orderRepository,
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            DatabaseWriteCoordinator writeCoordinator,
            TransactionTemplate transactionTemplate
    ) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.inventoryRepository = inventoryRepository;
        this.promoCodeRepository = promoCodeRepository;
        this.writeCoordinator = writeCoordinator;
        this.transactionTemplate = transactionTemplate;
    }

    public record OrderCreationOutcome(
            HttpStatus status,
            ExecutionBranch branch,
            OrderResponse order
    ) {
    }

    public OrderCreationOutcome createOrder(CreateOrderRequest request, String idempotencyKeyHeader) {
        validateOrderRequest(request);

        String resolvedIdempotencyKey = resolveIdempotencyKey(request, idempotencyKeyHeader);

        return writeCoordinator.executeWrite(() -> transactionTemplate.execute(txStatus -> {
            if (resolvedIdempotencyKey != null) {
                Optional<OrderEntity> existing = orderRepository.findByIdempotencyKey(resolvedIdempotencyKey);
                if (existing.isPresent()) {
                    ExecutionBranch replayBranch = ExecutionBranch.ORDER_IDEMPOTENT_REPLAY;
                    return new OrderCreationOutcome(
                            HttpStatus.OK,
                            replayBranch,
                            toOrderResponse(existing.get(), replayBranch)
                    );
                }
            }

            CustomerTier tier;
            try {
                tier = CustomerTier.fromValue(request.customerTier());
            } catch (IllegalArgumentException ex) {
                throw new BranchHttpException(
                        HttpStatus.BAD_REQUEST,
                        ExecutionBranch.ORDER_VALIDATION_ERROR,
                        "Invalid customerTier: " + request.customerTier());
            }

            long nowMs = System.currentTimeMillis();
            Map<String, Integer> aggregatedQuantities = new LinkedHashMap<>();
            for (OrderItemRequest item : request.items()) {
                aggregatedQuantities.merge(item.sku().trim(), item.quantity(), Integer::sum);
            }

            Map<String, ProductEntity> productMap = new LinkedHashMap<>();
            for (String sku : aggregatedQuantities.keySet()) {
                ProductEntity product = productRepository.findById(sku)
                        .orElseThrow(() -> new BranchHttpException(
                                HttpStatus.BAD_REQUEST,
                                ExecutionBranch.ORDER_VALIDATION_ERROR,
                                "Unknown product SKU in order: " + sku));
                if (!product.isActive()) {
                    throw new BranchHttpException(
                            HttpStatus.CONFLICT,
                            ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                            "Discontinued SKU cannot be ordered: " + sku);
                }
                productMap.put(sku, product);
            }

            // Deduct stock transactionally; if any item lacks sufficient stock, throw 409 so Spring rolls back all updates
            for (Map.Entry<String, Integer> entry : aggregatedQuantities.entrySet()) {
                String sku = entry.getKey();
                int qtyNeeded = entry.getValue();
                InventoryEntity inventory = inventoryRepository.findById(sku)
                        .orElseThrow(() -> new BranchHttpException(
                                HttpStatus.CONFLICT,
                                ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                                "No inventory record for SKU: " + sku));

                if (inventory.getAvailableStock() < qtyNeeded) {
                    throw new BranchHttpException(
                            HttpStatus.CONFLICT,
                            ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                            "Insufficient stock for SKU " + sku
                                    + " (requested=" + qtyNeeded
                                    + ", available=" + inventory.getAvailableStock() + ")");
                }

                inventory.setAvailableStock(inventory.getAvailableStock() - qtyNeeded);
                inventory.setUpdatedAtEpochMs(nowMs);
                inventoryRepository.save(inventory);
            }

            BigDecimal subtotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            List<OrderLineEntity> orderLines = new ArrayList<>(request.items().size());
            String orderId = "ORD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);

            int lineNum = 1;
            for (OrderItemRequest item : request.items()) {
                String sku = item.sku().trim();
                ProductEntity product = productMap.get(sku);
                BigDecimal unitPrice = product.getPrice();
                BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(item.quantity()))
                        .setScale(2, RoundingMode.HALF_UP);
                subtotal = subtotal.add(lineTotal);
                orderLines.add(new OrderLineEntity(
                        orderId + "-L" + lineNum,
                        lineNum,
                        sku,
                        product.getName(),
                        item.quantity(),
                        unitPrice,
                        lineTotal
                ));
                lineNum++;
            }

            BigDecimal discount = computeOrderDiscount(subtotal, tier, request.promoCode(), nowMs);
            BigDecimal discountedSubtotal = subtotal.subtract(discount).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            BigDecimal tax = discountedSubtotal.multiply(TAX_RATE).setScale(2, RoundingMode.HALF_UP);

            boolean isExpeditedOrVip = request.expedited() || tier.isVipEligible();
            BigDecimal shipping;
            if (tier.isVipEligible()) {
                shipping = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            } else if (request.expedited()) {
                shipping = EXPEDITED_SHIPPING;
            } else if (discountedSubtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0) {
                shipping = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            } else {
                shipping = STANDARD_SHIPPING;
            }

            BigDecimal total = discountedSubtotal.add(tax).add(shipping).setScale(2, RoundingMode.HALF_UP);

            ExecutionBranch branch = isExpeditedOrVip
                    ? ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP
                    : ExecutionBranch.ORDER_CREATED_STANDARD;
            String status = isExpeditedOrVip ? "PRIORITY_CONFIRMED" : "CONFIRMED";
            int loyaltyPoints = isExpeditedOrVip
                    ? Math.max(10, total.setScale(0, RoundingMode.FLOOR).intValue() * 2)
                    : 0;

            OrderEntity order = new OrderEntity(
                    orderId,
                    resolvedIdempotencyKey,
                    request.customerId().trim(),
                    tier.name(),
                    status,
                    isExpeditedOrVip,
                    loyaltyPoints,
                    subtotal,
                    discount,
                    tax,
                    shipping,
                    total,
                    nowMs
            );
            for (OrderLineEntity line : orderLines) {
                order.addLine(line);
            }

            OrderEntity saved = orderRepository.saveAndFlush(order);
            return new OrderCreationOutcome(HttpStatus.CREATED, branch, toOrderResponse(saved, branch));
        }));
    }

    @Transactional(readOnly = true)
    public BranchOutcome<OrderResponse> getOrderById(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            throw new BranchHttpException(
                    HttpStatus.NOT_FOUND,
                    ExecutionBranch.ORDER_NOT_FOUND,
                    "Order ID must not be blank");
        }
        String normalizedId = orderId.trim();
        OrderEntity order = orderRepository.findById(normalizedId)
                .orElseThrow(() -> new BranchHttpException(
                        HttpStatus.NOT_FOUND,
                        ExecutionBranch.ORDER_NOT_FOUND,
                        "Order not found: " + normalizedId));

        ExecutionBranch branch = ExecutionBranch.ORDER_FOUND;
        return new BranchOutcome<>(branch, toOrderResponse(order, branch));
    }

    private BigDecimal computeOrderDiscount(
            BigDecimal subtotal,
            CustomerTier tier,
            String promoCodeRaw,
            long nowMs
    ) {
        if (promoCodeRaw != null && !promoCodeRaw.isBlank()) {
            String code = promoCodeRaw.trim().toUpperCase(Locale.ROOT);
            Optional<PromoCodeEntity> promoOpt = promoCodeRepository.findById(code);
            if (promoOpt.isPresent()) {
                PromoCodeEntity promo = promoOpt.get();
                if (!promo.isExpired(nowMs) && subtotal.compareTo(promo.getMinSpend()) >= 0) {
                    BigDecimal rate = promo.getDiscountPercent()
                            .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
                    return subtotal.multiply(rate).setScale(2, RoundingMode.HALF_UP);
                }
            }
        }
        if (tier == CustomerTier.PLATINUM) {
            return subtotal.multiply(PLATINUM_DISCOUNT_RATE).setScale(2, RoundingMode.HALF_UP);
        }
        if (tier == CustomerTier.VIP) {
            return subtotal.multiply(VIP_DISCOUNT_RATE).setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private static void validateOrderRequest(CreateOrderRequest request) {
        if (request == null) {
            throw new BranchHttpException(
                    HttpStatus.BAD_REQUEST,
                    ExecutionBranch.ORDER_VALIDATION_ERROR,
                    "Order request body is required");
        }
        if (request.customerId() == null || request.customerId().isBlank()) {
            throw new BranchHttpException(
                    HttpStatus.BAD_REQUEST,
                    ExecutionBranch.ORDER_VALIDATION_ERROR,
                    "customerId must not be blank");
        }
        if (!isValidPaymentToken(request.paymentToken())) {
            throw new BranchHttpException(
                    HttpStatus.BAD_REQUEST,
                    ExecutionBranch.ORDER_VALIDATION_ERROR,
                    "Invalid or declined paymentToken");
        }
        if (request.items() == null || request.items().isEmpty()) {
            throw new BranchHttpException(
                    HttpStatus.BAD_REQUEST,
                    ExecutionBranch.ORDER_VALIDATION_ERROR,
                    "Order must contain at least one item");
        }
        for (OrderItemRequest item : request.items()) {
            if (item == null || item.sku() == null || item.sku().isBlank()) {
                throw new BranchHttpException(
                        HttpStatus.BAD_REQUEST,
                        ExecutionBranch.ORDER_VALIDATION_ERROR,
                        "Order item SKU must not be blank");
            }
            if (item.quantity() <= 0 || item.quantity() > 10_000) {
                throw new BranchHttpException(
                        HttpStatus.BAD_REQUEST,
                        ExecutionBranch.ORDER_VALIDATION_ERROR,
                        "Order item quantity must be between 1 and 10000");
            }
        }
    }

    private static boolean isValidPaymentToken(String paymentToken) {
        if (paymentToken == null || paymentToken.isBlank()) {
            return false;
        }
        String trimmed = paymentToken.trim();
        if (trimmed.length() < 4) {
            return false;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        return !upper.startsWith("INVALID")
                && !upper.startsWith("DECLINED")
                && !upper.equals("BAD_TOKEN");
    }

    private static String resolveIdempotencyKey(CreateOrderRequest request, String headerKey) {
        if (headerKey != null && !headerKey.isBlank()) {
            return headerKey.trim();
        }
        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            return request.idempotencyKey().trim();
        }
        return null;
    }

    private static OrderResponse toOrderResponse(OrderEntity entity, ExecutionBranch branch) {
        List<OrderLineResponse> lines = entity.getLines().stream()
                .map(line -> new OrderLineResponse(
                        line.getSku(),
                        line.getProductName(),
                        line.getQuantity(),
                        line.getUnitPrice(),
                        line.getLineTotal()
                ))
                .toList();

        return new OrderResponse(
                entity.getOrderId(),
                entity.getIdempotencyKey(),
                entity.getCustomerId(),
                entity.getCustomerTier(),
                entity.getStatus(),
                entity.isExpedited(),
                entity.getLoyaltyPointsEarned(),
                entity.getSubtotal(),
                entity.getDiscountAmount(),
                entity.getTaxAmount(),
                entity.getShippingAmount(),
                entity.getTotalAmount(),
                Instant.ofEpochMilli(entity.getCreatedAtEpochMs()),
                lines,
                branch
        );
    }
}
