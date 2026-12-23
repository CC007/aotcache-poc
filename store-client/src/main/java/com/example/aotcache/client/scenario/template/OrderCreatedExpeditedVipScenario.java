package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CreateOrderRequest;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.OrderItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#ORDER_CREATED_EXPEDITED_VIP}.
 */
public record OrderCreatedExpeditedVipScenario(int sequenceIndex) implements OrderCreateScenarioTemplate {

    public OrderCreatedExpeditedVipScenario {
        BranchScenarioTemplate.requireNonNegativeSequenceIndex(sequenceIndex);
    }

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP;
    }

    @Override
    public String idempotencyKey() {
        return "idem-vip-" + sequenceIndex;
    }

    @Override
    public CreateOrderRequest requestBody() {
        return new CreateOrderRequest(
                "cust-ord-vip-" + sequenceIndex,
                CustomerTier.VIP,
                SEED_VALID_PROMO_CODE,
                "tok_valid_vip_" + sequenceIndex,
                true,
                List.of(new OrderItemRequest(SEED_SECONDARY_ACTIVE_SKU, 1))
        );
    }

    @Override
    public String description() {
        return "VIP expedited priority checkout persisting loyalty points";
    }
}
