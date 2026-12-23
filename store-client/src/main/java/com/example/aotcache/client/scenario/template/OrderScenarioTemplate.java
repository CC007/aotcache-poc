package com.example.aotcache.client.scenario.template;

/**
 * Domain-tier sealed interface for {@code ORDERS} {@link BranchScenarioTemplate} implementations.
 */
public sealed interface OrderScenarioTemplate extends BranchScenarioTemplate
        permits OrderCreateScenarioTemplate, OrderFoundScenario, OrderNotFoundScenario {
}
