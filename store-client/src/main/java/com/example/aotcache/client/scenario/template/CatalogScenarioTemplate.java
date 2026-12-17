package com.example.aotcache.client.scenario.template;

/**
 * Domain-tier sealed interface for {@code CATALOG} {@link BranchScenarioTemplate} implementations.
 */
public sealed interface CatalogScenarioTemplate extends BranchScenarioTemplate
        permits CatalogFastHotListScenario,
                CatalogFilteredSortedScenario,
                ProductDetailActiveScenario,
                ProductDetailDiscontinuedScenario,
                ProductNotFoundScenario {
}
