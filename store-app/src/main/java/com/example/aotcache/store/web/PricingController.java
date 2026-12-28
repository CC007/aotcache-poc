package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.PRICING_QUOTE;

import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.store.service.PricingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoint for pricing quotes, emitting the execution branch header. */
@RestController
public class PricingController {
    private final PricingService pricingService;

    public PricingController(PricingService pricingService) {
        this.pricingService = pricingService;
    }

    @PostMapping(PRICING_QUOTE)
    public ResponseEntity<PriceQuoteResponse> quote(@Valid @RequestBody PriceQuoteRequest body) {
        return BranchResponse.of(pricingService.calculateQuote(body));
    }
}
