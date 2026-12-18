package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.PriceQuoteRequest;

/**
 * Domain-tier sealed interface for {@code PRICING} quote {@link BranchScenarioTemplate} implementations.
 */
public sealed interface PricingQuoteScenarioTemplate extends BranchScenarioTemplate
        permits QuoteStandardScenario,
                QuoteVipTierScenario,
                QuotePromoAppliedScenario,
                QuoteBulkDiscountScenario,
                QuotePromoRejectedScenario {

    @Override
    default String requestPath() {
        return ApiPaths.PRICING_QUOTE;
    }

    @Override
    PriceQuoteRequest requestBody();
}
