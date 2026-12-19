package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.PRICING_QUOTE;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.store.service.PricingService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for dynamic pricing quotes ({@code POST /api/pricing/quote}),
 * emitting {@link ApiHeaders#EXECUTION_BRANCH} across all 5 Pricing execution branches.
 */
@RestController
public class PricingController {

    private final PricingService pricingService;

    public PricingController(PricingService pricingService) {
        this.pricingService = requireNonNull(pricingService, "pricingService");
    }

    @PostMapping(PRICING_QUOTE)
    public ResponseEntity<PriceQuoteResponse> quote(@RequestBody PriceQuoteRequest request) {
        return BranchResponse.of(pricingService.calculateQuote(request));
    }
}
