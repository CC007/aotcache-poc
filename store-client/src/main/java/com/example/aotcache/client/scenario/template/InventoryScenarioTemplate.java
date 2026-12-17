package com.example.aotcache.client.scenario.template;

/**
 * Domain-tier sealed interface for {@code INVENTORY} {@link BranchScenarioTemplate} implementations.
 */
public sealed interface InventoryScenarioTemplate extends BranchScenarioTemplate
        permits InventoryInStockScenario,
                InventoryLowStockAlertScenario,
                ReserveFullScenario,
                ReservePartialAllowedScenario,
                ReserveOutOfStockScenario {
}
