package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.OrderItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#ORDER_REJECTED_INSUFFICIENT_STOCK}.
 */
public record OrderRejectedInsufficientStockScenario(int sequenceIndex) implements OrderCreateScenarioTemplate {

    public OrderRejectedInsufficientStockScenario {
        BranchScenarioTemplate.requireNonNegativeSequenceIndex(sequenceIndex);
    }

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
    }

    @Override
    public String idempotencyKey() {
        return "idem-oos-" + sequenceIndex;
    }

    @Override
    public CreateOrderRequest requestBody() {
        return new CreateOrderRequest(
                "cust-ord-oos-" + sequenceIndex,
                CustomerTier.STANDARD,
                null,
                "tok_valid_oos_" + sequenceIndex,
                false,
                List.of(new OrderItemRequest(SEED_OUT_OF_STOCK_SKU, 5))
        );
    }

    @Override
    public String description() {
        return "Transactional checkout rolled back due to insufficient stock (409)";
    }
}
