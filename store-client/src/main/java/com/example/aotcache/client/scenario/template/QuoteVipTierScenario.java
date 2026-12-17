package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.QuoteItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#QUOTE_VIP_TIER}.
 */
public record QuoteVipTierScenario() implements PricingQuoteScenarioTemplate {

    private static final PriceQuoteRequest REQUEST = new PriceQuoteRequest(
            "cust-vip-202",
            CustomerTier.VIP,
            null,
            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 2))
    );

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.QUOTE_VIP_TIER;
    }

    @Override
    public PriceQuoteRequest requestBody() {
        return REQUEST;
    }

    @Override
    public String description() {
        return "VIP/PLATINUM loyalty tier discount quote";
    }
}
