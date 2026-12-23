package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.OrderItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#ORDER_VALIDATION_ERROR}.
 */
public record OrderValidationErrorScenario(int sequenceIndex) implements OrderCreateScenarioTemplate {

    public OrderValidationErrorScenario {
        BranchScenarioTemplate.requireNonNegativeSequenceIndex(sequenceIndex);
    }

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.ORDER_VALIDATION_ERROR;
    }

    @Override
    public String idempotencyKey() {
        return "idem-invalid-" + sequenceIndex;
    }

    @Override
    public CreateOrderRequest requestBody() {
        return new CreateOrderRequest(
                "cust-ord-invalid-" + sequenceIndex,
                CustomerTier.STANDARD,
                null,
                "",
                false,
                List.of(new OrderItemRequest(SEED_ACTIVE_SKU, 0))
        );
    }

    @Override
    public String description() {
        return "Invalid order payload/quantity/payment token rejected with 400 Bad Request";
    }
}
