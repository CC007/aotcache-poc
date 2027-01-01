package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.IDEMPOTENCY_KEY;
import static com.example.aotcache.contract.ApiPaths.ORDERS;
import static com.example.aotcache.contract.ApiPaths.ORDER_BY_ID_TEMPLATE;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.store.service.OrderService;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for the Orders domain ({@code POST /api/orders} across 5 checkout branches
 * and {@code GET /api/orders/{orderId}} across {@code ORDER_FOUND} and {@code ORDER_NOT_FOUND}),
 * validating payloads via Jakarta Bean Validation and emitting {@link ApiHeaders#EXECUTION_BRANCH}
 * on every response.
 */
@Validated
@RestController
public class OrderController {

    public static final String ORDER_FOUND_BRANCH = "ORDER_FOUND";
    public static final String ORDER_NOT_FOUND_BRANCH = "ORDER_NOT_FOUND";

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = requireNonNull(orderService, "orderService");
    }

    @PostMapping(ORDERS)
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @NotNull @RequestBody ValidatedOrderPayload payload) {
        try {
            return createWithStockRetry(payload.toContractRequest(), idempotencyKey);
        } catch (DataIntegrityViolationException ex) {
            return orderService.findReplay(idempotencyKey)
                    .map(BranchResponse::of)
                    .orElseThrow(() -> ex);
        } catch (BranchBusinessException ex) {
            if (ex.getBranch() != ORDER_REJECTED_INSUFFICIENT_STOCK) {
                throw ex;
            }
            return orderService.findReplay(idempotencyKey)
                    .map(BranchResponse::of)
                    .orElseThrow(() -> ex);
        }
    }

    private ResponseEntity<OrderResponse> createWithStockRetry(CreateOrderRequest request, String idempotencyKey) {
        for (var attempt = 0; ; attempt++) {
            try {
                return BranchResponse.of(orderService.createOrder(request, idempotencyKey));
            } catch (OptimisticLockingFailureException | OptimisticLockException ex) {
                if (attempt >= 2) {
                    throw new BranchBusinessException(ORDER_REJECTED_INSUFFICIENT_STOCK, "INVENTORY_CONFLICT",
                            "Inventory changed concurrently; retry the order");
                }
            }
        }
    }

    @GetMapping(ORDER_BY_ID_TEMPLATE)
    public ResponseEntity<?> getOrder(
            @PathVariable("orderId") String orderId,
            HttpServletRequest request) {
        var found = orderService.findOrderById(orderId);
        if (found.isPresent()) {
            return BranchResponse.status(HttpStatus.OK, ORDER_FOUND_BRANCH, found.orElseThrow());
        }
        return buildOrderNotFoundResponse(orderId, request);
    }

    private static ResponseEntity<ApiErrorResponse> buildOrderNotFoundResponse(
            String rawOrderId,
            HttpServletRequest request) {
        var normalizedId = rawOrderId == null ? "" : rawOrderId.trim();
        var path = request != null && request.getRequestURI() != null
                ? request.getRequestURI()
                : ORDERS + "/" + normalizedId;
        var body = new ApiErrorResponse(
                ORDER_NOT_FOUND_BRANCH,
                "Order '" + normalizedId + "' was not found",
                HttpStatus.NOT_FOUND.value(),
                path,
                null,
                Instant.now(),
                Map.of("orderId", normalizedId));
        return BranchResponse.status(HttpStatus.NOT_FOUND, ORDER_NOT_FOUND_BRANCH, body);
    }

    /**
     * Bean-Validation-annotated wire payload matching {@link CreateOrderRequest} JSON structure so
     * Spring MVC exercises Hibernate Validator ({@code @Valid} / {@code MethodArgumentNotValidException})
     * during AOT training and production checkout calls while keeping {@code :api-contract} pure.
     */
    public record ValidatedOrderPayload(
            @NotBlank(message = "customerId must not be blank")
            @JsonProperty("customerId") String customerId,

            @JsonProperty("customerTier") CustomerTier customerTier,

            @JsonProperty("promoCode") String promoCode,

            @NotBlank(message = "paymentToken must not be blank")
            @JsonProperty("paymentToken") String paymentToken,

            @JsonProperty("expeditedShipping") boolean expeditedShipping,

            @NotEmpty(message = "items must contain at least one order line")
            @JsonProperty("items") List<@NotNull(message = "order item must not be null") @Valid ValidatedOrderItem> items) {

        public CreateOrderRequest toContractRequest() {
            var contractItems = items == null
                    ? List.<OrderItemRequest>of()
                    : items.stream()
                            .map(item -> item == null ? null : new OrderItemRequest(item.sku(), item.quantity()))
                            .toList();
            return new CreateOrderRequest(
                    customerId,
                    customerTier,
                    promoCode,
                    paymentToken,
                    expeditedShipping,
                    contractItems);
        }
    }

    public record ValidatedOrderItem(
            @NotBlank(message = "sku must not be blank")
            @JsonProperty("sku") String sku,

            @Positive(message = "quantity must be positive")
            @JsonProperty("quantity") int quantity) {
    }
}
