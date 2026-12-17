package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.QuoteItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#QUOTE_BULK_DISCOUNT}.
 */
public record QuoteBulkDiscountScenario() implements PricingQuoteScenarioTemplate {

    private static final PriceQuoteRequest REQUEST = new PriceQuoteRequest(
            "cust-std-104",
            CustomerTier.STANDARD,
            null,
            List.of(new QuoteItemRequest(SEED_SECONDARY_ACTIVE_SKU, 6))
    );

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.QUOTE_BULK_DISCOUNT;
    }

    @Override
    public PriceQuoteRequest requestBody() {
        return REQUEST;
    }

    @Override
    public String description() {
        return "Multi-unit bulk quantity break discount quote";
    }
}
