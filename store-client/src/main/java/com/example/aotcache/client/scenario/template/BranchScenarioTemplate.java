package com.example.aotcache.client.scenario.template;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Multi-tiered sealed scenario request template hierarchy for all 22 {@link ExecutionBranch} paths,
 * shared between {@code :integration-tests} and {@code :perf-benchmark}.
 *
 * <p>Organized into four domain-level sealed sub-interfaces ({@link CatalogScenarioTemplate},
 * {@link PricingQuoteScenarioTemplate}, {@link InventoryScenarioTemplate}, and
 * {@link OrderScenarioTemplate}), with a dedicated record implementation per {@link ExecutionBranch}
 * so {@link #forBranch(ExecutionBranch, int)} maps each branch via a single constructor call.
 */
public sealed interface BranchScenarioTemplate
        permits CatalogScenarioTemplate,
                PricingQuoteScenarioTemplate,
                InventoryScenarioTemplate,
                OrderScenarioTemplate {

    String SEED_ACTIVE_SKU = "SKU-HOT-001";
    String SEED_SECONDARY_ACTIVE_SKU = "SKU-HOT-002";
    String SEED_DISCONTINUED_SKU = "SKU-DISC-001";
    String SEED_MISSING_SKU = "SKU-MISSING-999";
    String SEED_LOW_STOCK_SKU = "SKU-LOW-001";
    String SEED_SCARCE_RESERVE_SKU = "SKU-SCARCE-001";
    String SEED_OUT_OF_STOCK_SKU = "SKU-OOS-001";

    String SEED_VALID_PROMO_CODE = "FLASH10";
    String SEED_EXPIRED_PROMO_CODE = "EXPIRED99";
    String SEED_REPLAY_IDEMPOTENCY_KEY = "idem-seed-replay-001";
    String SEED_ORDER_ID = "ord-seed-001";
    String SEED_MISSING_ORDER_ID = "ord-missing-999";

    ExecutionBranch branch();

    default BranchCategory category() {
        return branch().category();
    }

    default String httpMethod() {
        return branch().httpMethod();
    }

    String requestPath();

    default int expectedHttpStatus() {
        return branch().expectedHttpStatus();
    }

    default Map<String, String> headers() {
        return Map.of();
    }

    default @Nullable Object requestBody() {
        return null;
    }

    String description();

    default boolean hasRequestBody() {
        return requestBody() != null;
    }

    static int requireNonNegativeSequenceIndex(int sequenceIndex) {
        if (sequenceIndex < 0) {
            throw new IllegalArgumentException("sequenceIndex must be >= 0, got: " + sequenceIndex);
        }
        return sequenceIndex;
    }

    /**
     * Builds the canonical deterministic scenario template for a given {@link ExecutionBranch}
     * and sequence index (allowing unique idempotency keys and customer tokens on stateful calls).
     */
    static BranchScenarioTemplate forBranch(ExecutionBranch branch, int sequenceIndex) {
        Objects.requireNonNull(branch, "branch");
        requireNonNegativeSequenceIndex(sequenceIndex);

        return switch (branch) {
            case CATALOG_FAST_HOT_LIST -> new CatalogFastHotListScenario();
            case CATALOG_FILTERED_SORTED -> new CatalogFilteredSortedScenario();
            case PRODUCT_DETAIL_ACTIVE -> new ProductDetailActiveScenario();
            case PRODUCT_DETAIL_DISCONTINUED -> new ProductDetailDiscontinuedScenario();
            case PRODUCT_NOT_FOUND -> new ProductNotFoundScenario();
            case QUOTE_STANDARD -> new QuoteStandardScenario();
            case QUOTE_VIP_TIER -> new QuoteVipTierScenario();
            case QUOTE_PROMO_APPLIED -> new QuotePromoAppliedScenario();
            case QUOTE_BULK_DISCOUNT -> new QuoteBulkDiscountScenario();
            case QUOTE_PROMO_REJECTED -> new QuotePromoRejectedScenario();
            case INVENTORY_IN_STOCK -> new InventoryInStockScenario();
            case INVENTORY_LOW_STOCK_ALERT -> new InventoryLowStockAlertScenario();
            case RESERVE_FULL -> new ReserveFullScenario(sequenceIndex);
            case RESERVE_PARTIAL_ALLOWED -> new ReservePartialAllowedScenario(sequenceIndex);
            case RESERVE_OUT_OF_STOCK -> new ReserveOutOfStockScenario(sequenceIndex);
            case ORDER_CREATED_STANDARD -> new OrderCreatedStandardScenario(sequenceIndex);
            case ORDER_CREATED_EXPEDITED_VIP -> new OrderCreatedExpeditedVipScenario(sequenceIndex);
            case ORDER_IDEMPOTENT_REPLAY -> new OrderIdempotentReplayScenario();
            case ORDER_REJECTED_INSUFFICIENT_STOCK -> new OrderRejectedInsufficientStockScenario(sequenceIndex);
            case ORDER_VALIDATION_ERROR -> new OrderValidationErrorScenario(sequenceIndex);
            case ORDER_FOUND -> new OrderFoundScenario();
            case ORDER_NOT_FOUND -> new OrderNotFoundScenario();
        };
    }

    /**
     * Convenience overload equivalent to {@code forBranch(branch, 0)}.
     */
    static BranchScenarioTemplate forBranch(ExecutionBranch branch) {
        return forBranch(branch, 0);
    }
}
