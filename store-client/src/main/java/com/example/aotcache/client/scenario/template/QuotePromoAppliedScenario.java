package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.QuoteItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#QUOTE_PROMO_APPLIED}.
 */
public record QuotePromoAppliedScenario() implements PricingQuoteScenarioTemplate {

    private static final PriceQuoteRequest REQUEST = new PriceQuoteRequest(
            "cust-std-103",
            CustomerTier.STANDARD,
            SEED_VALID_PROMO_CODE,
            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))
    );

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.QUOTE_PROMO_APPLIED;
    }

    @Override
    public PriceQuoteRequest requestBody() {
        return REQUEST;
    }

    @Override
    public String description() {
        return "Valid promo coupon applied to qualifying cart";
    }
}
