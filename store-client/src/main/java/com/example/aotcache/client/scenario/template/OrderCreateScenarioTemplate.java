package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.CreateOrderRequest;

import java.util.Map;

/** Request defaults shared by order creation scenarios. */
public sealed interface OrderCreateScenarioTemplate extends OrderScenarioTemplate
        permits OrderCreatedStandardScenario, OrderCreatedExpeditedVipScenario,
                OrderIdempotentReplayScenario, OrderRejectedInsufficientStockScenario,
                OrderValidationErrorScenario {

    String idempotencyKey();

    @Override
    default String requestPath() {
        return ApiPaths.ORDERS;
    }

    @Override
    default Map<String, String> headers() {
        return Map.of(ApiHeaders.IDEMPOTENCY_KEY, idempotencyKey());
    }

    @Override
    CreateOrderRequest requestBody();
}
