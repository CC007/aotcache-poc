package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.QuoteItemRequest;

import java.util.List;

/**
 * Deterministic scenario template for {@link ExecutionBranch#QUOTE_PROMO_REJECTED}.
 */
public record QuotePromoRejectedScenario() implements PricingQuoteScenarioTemplate {

    private static final PriceQuoteRequest REQUEST = new PriceQuoteRequest(
            "cust-std-105",
            CustomerTier.STANDARD,
            SEED_EXPIRED_PROMO_CODE,
            List.of(new QuoteItemRequest(SEED_ACTIVE_SKU, 1))
    );

    @Override
    public ExecutionBranch branch() {
        return ExecutionBranch.QUOTE_PROMO_REJECTED;
    }

    @Override
    public PriceQuoteRequest requestBody() {
        return REQUEST;
    }

    @Override
    public String description() {
        return "Expired or invalid promo code rejected with 422 Unprocessable Entity";
    }
}
