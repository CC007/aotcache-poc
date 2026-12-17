package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.QuoteItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#QUOTE_STANDARD}.
 */
public record QuoteStandardScenario() implements PricingQuoteScenarioTemplate {

    private static final PriceQuoteRequest REQUEST = new PriceQuoteRequest(
            "cust-std-101",
            CustomerTier.STANDARD,
            null,
            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))
    );

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.QUOTE_STANDARD;
    }

    @Override
    public PriceQuoteRequest requestBody() {
        return REQUEST;
    }

    @Override
    public String description() {
        return "Standard customer tier quote with baseline tax and shipping";
    }
}
