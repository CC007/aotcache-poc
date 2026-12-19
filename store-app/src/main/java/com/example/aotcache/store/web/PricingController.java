package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.PRICING_QUOTE;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.store.service.PricingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for dynamic pricing quotes ({@code POST /api/pricing/quote}),
 * validating payloads via Jakarta Bean Validation and emitting {@link ApiHeaders#EXECUTION_BRANCH}
 * across all 5 Pricing execution branches.
 */
@Validated
@RestController
public class PricingController {

    private final PricingService pricingService;

    public PricingController(PricingService pricingService) {
        this.pricingService = requireNonNull(pricingService, "pricingService");
    }

    @PostMapping(PRICING_QUOTE)
    public ResponseEntity<PriceQuoteResponse> quote(@Valid @NotNull @RequestBody ValidatedPriceQuoteBody body) {
        return BranchResponse.of(pricingService.calculateQuote(body.toContractRequest()));
    }

    public record ValidatedPriceQuoteBody(
            @Nullable String customerId,
            @Nullable CustomerTier customerTier,
            @Nullable String promoCode,
            @NotEmpty(message = "Quote request must contain at least one item")
            @Nullable List<@NotNull @Valid ValidatedQuoteLine> items) {

        public PriceQuoteRequest toContractRequest() {
            var mappedItems = items == null
                    ? List.<QuoteItemRequest>of()
                    : items.stream()
                            .filter(Objects::nonNull)
                            .map(ValidatedQuoteLine::toContractItem)
                            .toList();
            return new PriceQuoteRequest(customerId, customerTier, promoCode, mappedItems);
        }
    }

    public record ValidatedQuoteLine(
            @NotBlank(message = "Quote line item SKU must not be blank") @Nullable String sku,
            @Positive(message = "Quote line item quantity must be positive") int quantity) {

        public QuoteItemRequest toContractItem() {
            return new QuoteItemRequest(sku, quantity);
        }
    }
}
