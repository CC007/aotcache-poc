package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.OrderItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#ORDER_IDEMPOTENT_REPLAY}.
 */
public record OrderIdempotentReplayScenario() implements OrderCreateScenarioTemplate {

    private static final CreateOrderRequest REQUEST = new CreateOrderRequest(
            "cust-ord-replay",
            CustomerTier.STANDARD,
            null,
            "tok_valid_replay_001",
            false,
            List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))
    );

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.ORDER_IDEMPOTENT_REPLAY;
    }

    @Override
    public String idempotencyKey() {
        return SEED_REPLAY_IDEMPOTENCY_KEY;
    }

    @Override
    public CreateOrderRequest requestBody() {
        return REQUEST;
    }

    @Override
    public String description() {
        return "Duplicate Idempotency-Key checkout returning cached persisted order";
    }
}
