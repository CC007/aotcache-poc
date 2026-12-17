package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;

/**
 * Deterministic scenario template for {@link ExecutionBranch#RESERVE_FULL}.
 */
public record ReserveFullScenario(int sequenceIndex) implements InventoryScenarioTemplate {

    public ReserveFullScenario {
        BranchScenarioTemplate.requireNonNegativeSequenceIndex(sequenceIndex);
    }

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.RESERVE_FULL;
    }

    @Override
    public String requestPath() {
        return ApiHeaders.INVENTORY_RESERVE_PATH;
    }

    @Override
    public InventoryReserveRequest requestBody() {
        return new InventoryReserveRequest(SEED_ACTIVE_SKU, 1, false, "cust-res-" + sequenceIndex);
    }

    @Override
    public String description() {
        return "Full stock reservation when requested quantity is available";
    }
}
