package com.example.aotcache.store.web;

import com.example.aotcache.store.contract.CreateOrderRequest;
import com.example.aotcache.store.contract.OrderResponse;
import com.example.aotcache.store.service.BranchOutcome;
import com.example.aotcache.store.service.OrderService;
import com.example.aotcache.store.service.OrderService.OrderCreationOutcome;
import com.example.aotcache.store.telemetry.BranchTelemetryRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final BranchTelemetryRegistry telemetryRegistry;

    public OrderController(OrderService orderService, BranchTelemetryRegistry telemetryRegistry) {
        this.orderService = orderService;
        this.telemetryRegistry = telemetryRegistry;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @RequestBody(required = false) CreateOrderRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKeyHeader
    ) {
        OrderCreationOutcome outcome = orderService.createOrder(request, idempotencyKeyHeader);
        return telemetryRegistry.respond(outcome.status(), outcome.branch(), outcome.order());
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(@PathVariable("orderId") String orderId) {
        BranchOutcome<OrderResponse> outcome = orderService.getOrderById(orderId);
        return telemetryRegistry.respond(HttpStatus.OK, outcome.branch(), outcome.payload());
    }
}
