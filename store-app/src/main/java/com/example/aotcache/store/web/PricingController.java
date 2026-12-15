package com.example.aotcache.store.web;

import com.example.aotcache.store.contract.PricingQuoteRequest;
import com.example.aotcache.store.contract.PricingQuoteResponse;
import com.example.aotcache.store.service.BranchOutcome;
import com.example.aotcache.store.service.PricingService;
import com.example.aotcache.store.telemetry.BranchTelemetryRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pricing")
public class PricingController {

    private final PricingService pricingService;
    private final BranchTelemetryRegistry telemetryRegistry;

    public PricingController(PricingService pricingService, BranchTelemetryRegistry telemetryRegistry) {
        this.pricingService = pricingService;
        this.telemetryRegistry = telemetryRegistry;
    }

    @PostMapping("/quote")
    public ResponseEntity<PricingQuoteResponse> quote(@RequestBody PricingQuoteRequest request) {
        BranchOutcome<PricingQuoteResponse> outcome = pricingService.calculateQuote(request);
        return telemetryRegistry.respond(HttpStatus.OK, outcome.branch(), outcome.payload());
    }
}
