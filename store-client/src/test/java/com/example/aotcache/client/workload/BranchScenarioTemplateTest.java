package com.example.aotcache.client.workload;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.contract.OrderCreateRequest;
import com.example.aotcache.contract.QuoteRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.HashSet;
import java.util.Set;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BranchScenarioTemplateTest {

    @Test
    void coversAllTwentyExecutionBranchesOneToOne() {
        assertThat(BranchScenarioTemplate.values()).hasSize(20);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            BranchScenarioTemplate template = BranchScenarioTemplate.forBranch(branch);
            assertThat(template.branch()).isEqualTo(branch);
            assertThat(template.category()).isEqualTo(branch.category());
            assertThat(template.description()).isNotBlank();
        }
    }

    @ParameterizedTest
    @EnumSource(BranchScenarioTemplate.class)
    void defaultAndSeededRequestsAlignWithBranchMethodStatusAndPath(BranchScenarioTemplate template) {
        ScenarioRequest defaultReq = template.defaultRequest();
        assertThat(defaultReq.expectedBranch()).isEqualTo(template.branch());
        assertThat(defaultReq.httpMethod()).isEqualTo(template.branch().httpMethod());
        assertThat(defaultReq.expectedHttpStatus()).isEqualTo(template.branch().expectedHttpStatus());
        assertThat(defaultReq.requestPath()).startsWith("/api/");

        ScenarioRequest first = template.nextRequest(new SplittableRandom(12345L), 7L);
        ScenarioRequest second = template.nextRequest(new SplittableRandom(12345L), 7L);
        assertThat(first).isEqualTo(second);
    }

    @Test
    void catalogScenariosDistinguishHotListFromFilteredSortedQuery() {
        ScenarioRequest.CatalogListRequest hotList =
                (ScenarioRequest.CatalogListRequest) BranchScenarioTemplate.CATALOG_FAST_HOT_LIST.defaultRequest();
        assertThat(hotList.queryParams().isFilteredOrSorted()).isFalse();
        assertThat(hotList.requestPath()).isEqualTo(ApiPaths.PRODUCTS);

        ScenarioRequest.CatalogListRequest filtered =
                (ScenarioRequest.CatalogListRequest) BranchScenarioTemplate.CATALOG_FILTERED_SORTED.defaultRequest();
        assertThat(filtered.queryParams().isFilteredOrSorted()).isTrue();
        assertThat(filtered.requestPath())
                .startsWith(ApiPaths.PRODUCTS + "?")
                .contains("category=")
                .contains("minPrice=")
                .contains("maxPrice=")
                .contains("sort=");
    }

    @Test
    void productDetailScenariosTargetActiveDiscontinuedAndMissingSkuBands() {
        SplittableRandom random = new SplittableRandom(99L);

        ScenarioRequest.ProductDetailRequest active =
                (ScenarioRequest.ProductDetailRequest)
                        BranchScenarioTemplate.PRODUCT_DETAIL_ACTIVE.createRequest(random, 0);
        assertThat(parseSkuIndex(active.sku()))
                .isBetween(StoreFixtureConventions.HIGH_STOCK_SKU_START, StoreFixtureConventions.STANDARD_ACTIVE_SKU_END);

        ScenarioRequest.ProductDetailRequest discontinued =
                (ScenarioRequest.ProductDetailRequest)
                        BranchScenarioTemplate.PRODUCT_DETAIL_DISCONTINUED.createRequest(random, 1);
        assertThat(parseSkuIndex(discontinued.sku()))
                .isBetween(StoreFixtureConventions.DISCONTINUED_SKU_START, StoreFixtureConventions.DISCONTINUED_SKU_END);

        ScenarioRequest.ProductDetailRequest missing =
                (ScenarioRequest.ProductDetailRequest)
                        BranchScenarioTemplate.PRODUCT_NOT_FOUND.createRequest(random, 2);
        assertThat(parseSkuIndex(missing.sku()))
                .isBetween(StoreFixtureConventions.MISSING_SKU_START, StoreFixtureConventions.MISSING_SKU_END);
        assertThat(missing.expectedHttpStatus()).isEqualTo(404);
    }

    @Test
    void pricingQuoteScenariosProduceValidPayloadsForAllFivePricingBranches() {
        SplittableRandom random = new SplittableRandom(42L);

        QuoteRequest standard = ((ScenarioRequest.PricingQuoteScenarioRequest)
                BranchScenarioTemplate.QUOTE_STANDARD.createRequest(random, 1)).quoteRequest();
        assertThat(standard.customerTier()).isEqualTo(CustomerTier.STANDARD);
        assertThat(standard.promoCode()).isNull();
        assertThat(standard.items()).isNotEmpty();

        QuoteRequest vip = ((ScenarioRequest.PricingQuoteScenarioRequest)
                BranchScenarioTemplate.QUOTE_VIP_TIER.createRequest(random, 2)).quoteRequest();
        assertThat(vip.customerTier().isVipOrHigher()).isTrue();
        assertThat(vip.promoCode()).isNull();

        QuoteRequest promoApplied = ((ScenarioRequest.PricingQuoteScenarioRequest)
                BranchScenarioTemplate.QUOTE_PROMO_APPLIED.createRequest(random, 3)).quoteRequest();
        assertThat(promoApplied.promoCode()).isIn(StoreFixtureConventions.VALID_PROMO_CODES);

        QuoteRequest bulk = ((ScenarioRequest.PricingQuoteScenarioRequest)
                BranchScenarioTemplate.QUOTE_BULK_DISCOUNT.createRequest(random, 4)).quoteRequest();
        assertThat(bulk.items().getFirst().quantity())
                .isGreaterThanOrEqualTo(StoreFixtureConventions.BULK_DISCOUNT_MIN_QUANTITY);

        ScenarioRequest.PricingQuoteScenarioRequest rejectedScenario =
                (ScenarioRequest.PricingQuoteScenarioRequest)
                        BranchScenarioTemplate.QUOTE_PROMO_REJECTED.createRequest(random, 5);
        assertThat(rejectedScenario.quoteRequest().promoCode()).isIn(StoreFixtureConventions.REJECTED_PROMO_CODES);
        assertThat(rejectedScenario.expectedHttpStatus()).isEqualTo(422);
        assertThat(rejectedScenario.toPriceQuoteRequest().promoCode())
                .isEqualTo(rejectedScenario.quoteRequest().promoCode());
    }

    @Test
    void inventoryScenariosTargetAppropriateStockBandsAndPartialFlags() {
        SplittableRandom random = new SplittableRandom(77L);

        ScenarioRequest.InventoryStatusScenarioRequest inStock =
                (ScenarioRequest.InventoryStatusScenarioRequest)
                        BranchScenarioTemplate.INVENTORY_IN_STOCK.createRequest(random, 1);
        assertThat(parseSkuIndex(inStock.sku()))
                .isBetween(StoreFixtureConventions.HIGH_STOCK_SKU_START, StoreFixtureConventions.HIGH_STOCK_SKU_END);

        ScenarioRequest.InventoryStatusScenarioRequest lowStock =
                (ScenarioRequest.InventoryStatusScenarioRequest)
                        BranchScenarioTemplate.INVENTORY_LOW_STOCK_ALERT.createRequest(random, 2);
        assertThat(parseSkuIndex(lowStock.sku()))
                .isBetween(StoreFixtureConventions.LOW_STOCK_SKU_START, StoreFixtureConventions.LOW_STOCK_SKU_END);

        InventoryReserveRequest full = ((ScenarioRequest.InventoryReserveScenarioRequest)
                BranchScenarioTemplate.RESERVE_FULL.createRequest(random, 3)).reserveRequest();
        assertThat(full.allowPartial()).isFalse();
        assertThat(full.requestedQuantity()).isEqualTo(1);

        InventoryReserveRequest partial = ((ScenarioRequest.InventoryReserveScenarioRequest)
                BranchScenarioTemplate.RESERVE_PARTIAL_ALLOWED.createRequest(random, 4)).reserveRequest();
        assertThat(partial.allowPartial()).isTrue();
        assertThat(partial.requestedQuantity()).isEqualTo(StoreFixtureConventions.EXCESSIVE_QUANTITY);

        ScenarioRequest.InventoryReserveScenarioRequest oos =
                (ScenarioRequest.InventoryReserveScenarioRequest)
                        BranchScenarioTemplate.RESERVE_OUT_OF_STOCK.createRequest(random, 5);
        assertThat(parseSkuIndex(oos.reserveRequest().sku()))
                .isBetween(StoreFixtureConventions.OUT_OF_STOCK_SKU_START, StoreFixtureConventions.OUT_OF_STOCK_SKU_END);
        assertThat(oos.expectedHttpStatus()).isEqualTo(409);
    }

    @Test
    void orderScenariosUseUniqueIdempotencyKeysForFreshOrdersAndConstantSeededKeyForReplay() {
        SplittableRandom random = new SplittableRandom(2027L);
        Set<String> freshKeys = new HashSet<>();

        for (int seq = 0; seq < 25; seq++) {
            ScenarioRequest.OrderCreateScenarioRequest std =
                    (ScenarioRequest.OrderCreateScenarioRequest)
                            BranchScenarioTemplate.ORDER_CREATED_STANDARD.createRequest(random, seq);
            ScenarioRequest.OrderCreateScenarioRequest vip =
                    (ScenarioRequest.OrderCreateScenarioRequest)
                            BranchScenarioTemplate.ORDER_CREATED_EXPEDITED_VIP.createRequest(random, seq);

            assertThat(std.headers()).containsKey(ApiHeaders.IDEMPOTENCY_KEY);
            assertThat(vip.headers()).containsKey(ApiHeaders.IDEMPOTENCY_KEY);
            assertThat(vip.orderRequest().expeditedShipping()).isTrue();
            assertThat(vip.orderRequest().customerTier().isVipOrHigher()).isTrue();
            assertThat(std.toCreateOrderRequest().customerId()).isEqualTo(std.orderRequest().customerId());

            assertThat(freshKeys.add(std.idempotencyKey())).isTrue();
            assertThat(freshKeys.add(vip.idempotencyKey())).isTrue();
        }

        ScenarioRequest.OrderCreateScenarioRequest replayA =
                (ScenarioRequest.OrderCreateScenarioRequest)
                        BranchScenarioTemplate.ORDER_IDEMPOTENT_REPLAY.createRequest(random, 100);
        ScenarioRequest.OrderCreateScenarioRequest replayB =
                (ScenarioRequest.OrderCreateScenarioRequest)
                        BranchScenarioTemplate.ORDER_IDEMPOTENT_REPLAY.createRequest(random, 101);
        assertThat(replayA.idempotencyKey())
                .isEqualTo(StoreFixtureConventions.SEEDED_REPLAY_IDEMPOTENCY_KEY)
                .isEqualTo(replayB.idempotencyKey());
        assertThat(replayA.expectedHttpStatus()).isEqualTo(200);

        ScenarioRequest.OrderCreateScenarioRequest validationError =
                (ScenarioRequest.OrderCreateScenarioRequest)
                        BranchScenarioTemplate.ORDER_VALIDATION_ERROR.createRequest(random, 102);
        OrderCreateRequest invalidBody = validationError.orderRequest();
        assertThat(invalidBody.customerId()).isEmpty();
        assertThat(invalidBody.items().getFirst().quantity()).isLessThanOrEqualTo(0);
        assertThat(validationError.expectedHttpStatus()).isEqualTo(400);
    }

    @Test
    void orderLookupHelpersCoverFoundAndMissingOrdersAndValidateParameters() {
        ScenarioRequest.OrderLookupScenarioRequest seededLookup =
                BranchScenarioTemplate.seededOrderLookupRequest(new SplittableRandom(11L));
        assertThat(seededLookup.httpMethod()).isEqualTo("GET");
        assertThat(seededLookup.requestPath()).startsWith(ApiPaths.ORDERS + "/ORD-SEED-");
        assertThat(seededLookup.expectedHttpStatus()).isEqualTo(200);

        ScenarioRequest.OrderLookupScenarioRequest missingLookup =
                BranchScenarioTemplate.missingOrderLookupRequest();
        assertThat(missingLookup.requestPath())
                .isEqualTo(ApiPaths.orderById(StoreFixtureConventions.DEFAULT_MISSING_ORDER_ID));
        assertThat(missingLookup.expectedHttpStatus()).isEqualTo(404);

        assertThatThrownBy(() -> BranchScenarioTemplate.replayOrderRequest(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static int parseSkuIndex(String sku) {
        assertThat(sku).startsWith("SKU-");
        return Integer.parseInt(sku.substring("SKU-".length()));
    }
}
