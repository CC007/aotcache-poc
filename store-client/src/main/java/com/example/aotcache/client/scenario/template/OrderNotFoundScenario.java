package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ExecutionBranch;

/** Deterministic lookup of a missing order. */
public record OrderNotFoundScenario() implements OrderScenarioTemplate {
    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.ORDER_NOT_FOUND;
    }

    @Override
    public String requestPath() {
        return ApiPaths.orderById(SEED_MISSING_ORDER_ID);
    }

    @Override
    public String description() {
        return "Unknown order lookup returning 404 Not Found";
    }
}
