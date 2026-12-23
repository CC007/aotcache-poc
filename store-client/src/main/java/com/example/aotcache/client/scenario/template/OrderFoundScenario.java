package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ExecutionBranch;

/** Deterministic lookup of a seeded order. */
public record OrderFoundScenario() implements OrderScenarioTemplate {
    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.ORDER_FOUND;
    }

    @Override
    public String requestPath() {
        return ApiPaths.orderById(SEED_ORDER_ID);
    }

    @Override
    public String description() {
        return "Seeded order lookup returning 200 OK";
    }
}
