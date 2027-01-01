package com.example.aotcache.consumer;

import com.example.aotcache.contract.PriceQuoteRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

/** Compile-only consumer of the contract and its transitive validation API. */
public record PricingContractConsumer(@Valid @NotEmpty java.util.List<PriceQuoteRequest> requests) {
}
