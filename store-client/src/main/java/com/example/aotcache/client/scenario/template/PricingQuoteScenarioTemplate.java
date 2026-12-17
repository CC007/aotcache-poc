package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.ApiHeaders;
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
        return ApiHeaders.PRICING_QUOTE_PATH;
    }

    @Override
    PriceQuoteRequest requestBody();
}
