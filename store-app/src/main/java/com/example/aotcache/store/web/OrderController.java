package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.IDEMPOTENCY_KEY;
import static com.example.aotcache.contract.ApiPaths.ORDERS;
import static com.example.aotcache.contract.ApiPaths.ORDER_BY_ID_TEMPLATE;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_VALIDATION_ERROR;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderItemRequest;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.store.service.OrderService;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for the Orders domain ({@code POST /api/orders} across 5 checkout branches
 * and {@code GET /api/orders/{orderId}} across found/not-found paths), emitting
 * {@link ApiHeaders#EXECUTION_BRANCH} on every response.
 */
@RestController
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = requireNonNull(orderService, "orderService");
    }

    @PostMapping(ORDERS)
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) @Nullable String idempotencyKey,
            @Valid @RequestBody ValidatedOrderPayload payload) {
        return BranchResponse.of(orderService.createOrder(payload.toContractRequest(), idempotencyKey));
    }

    @GetMapping(ORDER_BY_ID_TEMPLATE)
    public ResponseEntity<OrderResponse> getOrder(@PathVariable("orderId") String orderId) {
        var result = orderService.findOrderById(orderId)
                .orElseThrow(() -> orderNotFound(orderId));
        return BranchResponse.status(HttpStatus.OK, result.branch(), result.body());
    }

    private static BranchBusinessException orderNotFound(@Nullable String rawOrderId) {
        var normalizedId = rawOrderId == null ? "" : rawOrderId.trim();
        return new BranchBusinessException(
                ORDER_VALIDATION_ERROR,
                HttpStatus.NOT_FOUND,
                "ORDER_NOT_FOUND",
                "Order '" + normalizedId + "' was not found",
                Map.of("orderId", normalizedId));
    }

    /**
     * Bean-Validation-annotated wire payload matching {@link CreateOrderRequest} JSON structure so
     * Spring MVC exercises Hibernate Validator ({@code @Valid} / {@code MethodArgumentNotValidException})
     * during AOT training and production checkout calls while keeping {@code :api-contract} pure.
     */
    public record ValidatedOrderPayload(
            @NotBlank(message = "customerId must not be blank")
            @JsonProperty("customerId") @Nullable String customerId,

            @JsonProperty("customerTier") @Nullable CustomerTier customerTier,

            @JsonProperty("promoCode") @Nullable String promoCode,

            @NotBlank(message = "paymentToken must not be blank")
            @JsonProperty("paymentToken") @Nullable String paymentToken,

            @JsonProperty("expeditedShipping") boolean expeditedShipping,

            @NotEmpty(message = "items must contain at least one order line")
            @JsonProperty("items")
            @Nullable List<@NotNull(message = "order item must not be null") @Valid ValidatedOrderItem> items) {

        public CreateOrderRequest toContractRequest() {
            var contractItems = items == null
                    ? List.<OrderItemRequest>of()
                    : items.stream()
                            .filter(Objects::nonNull)
                            .map(item -> new OrderItemRequest(item.sku(), item.quantity()))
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
            @JsonProperty("sku") @Nullable String sku,

            @Positive(message = "quantity must be positive")
            @JsonProperty("quantity") int quantity) {
    }
}
