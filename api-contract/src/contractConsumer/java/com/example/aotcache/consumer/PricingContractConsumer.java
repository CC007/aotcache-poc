package com.example.aotcache.consumer;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.QuoteItemRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.NotBlank;
import java.util.List;

/** Compile-only consumer of the contract's public Jackson and validation APIs. */
public record PricingContractConsumer(PriceQuoteRequest request) {
    public static PricingContractConsumer quote(String sku, int quantity) {
        return new PricingContractConsumer(new PriceQuoteRequest(null, null, null,
                List.of(new QuoteItemRequest(sku, quantity))));
    }

    public static ObjectMapper mapper() {
        return ContractJson.mapper();
    }

    public static NotBlank skuConstraint() throws NoSuchFieldException {
        return QuoteItemRequest.class.getDeclaredField("sku").getAnnotation(NotBlank.class);
    }
}
