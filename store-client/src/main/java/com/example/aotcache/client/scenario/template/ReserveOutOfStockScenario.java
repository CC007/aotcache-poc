package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;

/**
 * Deterministic scenario template for {@link ExecutionBranch#RESERVE_OUT_OF_STOCK}.
 */
public record ReserveOutOfStockScenario(int sequenceIndex) implements InventoryScenarioTemplate {

    public ReserveOutOfStockScenario {
        BranchScenarioTemplate.requireNonNegativeSequenceIndex(sequenceIndex);
    }

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.RESERVE_OUT_OF_STOCK;
    }

    @Override
    public String requestPath() {
        return ApiHeaders.INVENTORY_RESERVE_PATH;
    }

    @Override
    public InventoryReserveRequest requestBody() {
        return new InventoryReserveRequest(SEED_OUT_OF_STOCK_SKU, 2, false, "cust-oos-" + sequenceIndex);
    }

    @Override
    public String description() {
        return "Stock reservation rejected with 409 Conflict when stock is exhausted";
    }
}
