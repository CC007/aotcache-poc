package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.OrderItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#ORDER_CREATED_STANDARD}.
 */
public record OrderCreatedStandardScenario(int sequenceIndex) implements OrderCreateScenarioTemplate {

    public OrderCreatedStandardScenario {
        BranchScenarioTemplate.requireNonNegativeSequenceIndex(sequenceIndex);
    }

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.ORDER_CREATED_STANDARD;
    }

    @Override
    public String idempotencyKey() {
        return "idem-std-" + sequenceIndex;
    }

    @Override
    public CreateOrderRequest requestBody() {
        return new CreateOrderRequest(
                "cust-ord-std-" + sequenceIndex,
                CustomerTier.STANDARD,
                null,
                "tok_valid_std_" + sequenceIndex,
                false,
                List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 1))
        );
    }

    @Override
    public String description() {
        return "Standard transactional checkout persisting Order and OrderLines";
    }
}
