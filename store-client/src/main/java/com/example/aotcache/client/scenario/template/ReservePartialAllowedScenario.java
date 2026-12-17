package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;

/**
 * Deterministic scenario template for {@link ExecutionBranch#RESERVE_PARTIAL_ALLOWED}.
 */
public record ReservePartialAllowedScenario(int sequenceIndex) implements InventoryScenarioTemplate {

    public ReservePartialAllowedScenario {
        BranchScenarioTemplate.requireNonNegativeSequenceIndex(sequenceIndex);
    }

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
    }

    @Override
    public String requestPath() {
        return ApiHeaders.INVENTORY_RESERVE_PATH;
    }

    @Override
    public InventoryReserveRequest requestBody() {
        return new InventoryReserveRequest(SEED_SCARCE_RESERVE_SKU, 50, true, "cust-part-" + sequenceIndex);
    }

    @Override
    public String description() {
        return "Partial stock allocation when allowPartial=true and stock is scarce";
    }
}
