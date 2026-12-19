package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static com.example.aotcache.contract.ApiPaths.PRICING_QUOTE;
import static com.example.aotcache.contract.ApiPaths.inventoryBySku;
import static com.example.aotcache.contract.CustomerTier.STANDARD;
import static com.example.aotcache.contract.CustomerTier.VIP;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_IN_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_BULK_DISCOUNT;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_APPLIED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_REJECTED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_VIP_TIER;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_FULL;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_FULL;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_PARTIAL;
import static com.example.aotcache.store.service.PricingService.CURRENCY_USD;
import static com.example.aotcache.store.service.PricingService.STANDARD_SHIPPING_FEE;
import static com.example.aotcache.store.service.PricingService.ZERO;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_ACTIVE_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_EXPIRED_PROMO_CODE;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_LOW_STOCK_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_OUT_OF_STOCK_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_SCARCE_RESERVE_SKU;
import static com.example.aotcache.store.support.StoreTestFixtures.SEED_VALID_PROMO_CODE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.InventoryReserveResponse;
import com.example.aotcache.contract.InventoryStatusResponse;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.QuoteLineBreakdown;
import com.example.aotcache.store.service.InventoryService;
import com.example.aotcache.store.service.PricingService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {PricingController.class, InventoryController.class})
@ContextConfiguration(
        classes = {
            PricingController.class,
            InventoryController.class,
            GlobalApiExceptionHandler.class
        })
class PricingAndInventoryWebMvcTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-06-15T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PricingService pricingService;

    @MockitoBean
    private InventoryService inventoryService;

    @Test
    void pricingQuoteControllerEmitsSuccessExecutionBranches() throws Exception {
        when(pricingService.calculateQuote(any()))
                .thenReturn(BranchResult.of(QUOTE_STANDARD, sampleQuote(QUOTE_STANDARD, STANDARD, null)))
                .thenReturn(BranchResult.of(QUOTE_VIP_TIER, sampleQuote(QUOTE_VIP_TIER, VIP, null)))
                .thenReturn(BranchResult.of(
                        QUOTE_PROMO_APPLIED, sampleQuote(QUOTE_PROMO_APPLIED, STANDARD, SEED_VALID_PROMO_CODE)))
                .thenReturn(BranchResult.of(QUOTE_BULK_DISCOUNT, sampleQuote(QUOTE_BULK_DISCOUNT, STANDARD, null)));

        var validJson = """
                {
                  "customerId": "cust-1",
                  "customerTier": "STANDARD",
                  "items": [{"sku": "SKU-HOT-001", "quantity": 1}]
                }
                """;

        for (var expectedBranch : List.of(
                QUOTE_STANDARD, QUOTE_VIP_TIER, QUOTE_PROMO_APPLIED, QUOTE_BULK_DISCOUNT)) {
            mockMvc.perform(post(PRICING_QUOTE)
                            .contentType(APPLICATION_JSON)
                            .content(validJson))
                    .andExpect(status().isOk())
                    .andExpect(header().string(EXECUTION_BRANCH, expectedBranch.headerValue()))
                    .andExpect(jsonPath("$.appliedBranch").value(expectedBranch.name()));
        }
    }

    @Test
    void pricingQuoteControllerReturns422WithPromoRejectedBranchHeader() throws Exception {
        when(pricingService.calculateQuote(any()))
                .thenThrow(new BranchBusinessException(
                        QUOTE_PROMO_REJECTED,
                        "PROMO_EXPIRED",
                        "Promo code EXPIRED99 is expired",
                        Map.of("promoCode", SEED_EXPIRED_PROMO_CODE)));

        mockMvc.perform(post(PRICING_QUOTE)
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "cust-1",
                                  "customerTier": "STANDARD",
                                  "promoCode": "EXPIRED99",
                                  "items": [{"sku": "SKU-HOT-001", "quantity": 1}]
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(header().string(EXECUTION_BRANCH, QUOTE_PROMO_REJECTED.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("PROMO_EXPIRED"))
                .andExpect(jsonPath("$.branch").value(QUOTE_PROMO_REJECTED.name()));
    }

    @Test
    void pricingQuoteControllerRejectsMalformedPayloadsWith400ValidationError() throws Exception {
        mockMvc.perform(post(PRICING_QUOTE)
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "cust-bad",
                                  "customerTier": "STANDARD",
                                  "items": []
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.items").exists());

        mockMvc.perform(post(PRICING_QUOTE)
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "cust-bad",
                                  "items": [{"sku": "   ", "quantity": 0}]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void getInventoryStatusEmitsInStockLowStockAndNotFoundBranches() throws Exception {
        when(inventoryService.getInventoryStatus(SEED_ACTIVE_SKU))
                .thenReturn(BranchResult.of(
                        INVENTORY_IN_STOCK,
                        new InventoryStatusResponse(SEED_ACTIVE_SKU, 120, 2, 25, false, FIXED_INSTANT)));
        when(inventoryService.getInventoryStatus(SEED_LOW_STOCK_SKU))
                .thenReturn(BranchResult.of(
                        INVENTORY_LOW_STOCK_ALERT,
                        new InventoryStatusResponse(SEED_LOW_STOCK_SKU, 5, 1, 15, true, FIXED_INSTANT)));
        when(inventoryService.getInventoryStatus("SKU-MISSING-999"))
                .thenThrow(new BranchBusinessException(
                        PRODUCT_NOT_FOUND,
                        "PRODUCT_NOT_FOUND",
                        "Inventory record for SKU 'SKU-MISSING-999' was not found",
                        Map.of("sku", "SKU-MISSING-999")));

        mockMvc.perform(get(inventoryBySku(SEED_ACTIVE_SKU)))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, INVENTORY_IN_STOCK.headerValue()))
                .andExpect(jsonPath("$.lowStockAlert").value(false));

        mockMvc.perform(get(inventoryBySku(SEED_LOW_STOCK_SKU)))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, INVENTORY_LOW_STOCK_ALERT.headerValue()))
                .andExpect(jsonPath("$.lowStockAlert").value(true));

        mockMvc.perform(get(inventoryBySku("SKU-MISSING-999")))
                .andExpect(status().isNotFound())
                .andExpect(header().string(EXECUTION_BRANCH, PRODUCT_NOT_FOUND.headerValue()))
                .andExpect(jsonPath("$.branch").value(PRODUCT_NOT_FOUND.name()));
    }

    @Test
    void postInventoryReserveEmitsFullPartialAndOutOfStockBranches() throws Exception {
        when(inventoryService.reserveStock(any()))
                .thenReturn(BranchResult.of(
                        RESERVE_FULL,
                        new InventoryReserveResponse(
                                "resv-1", SEED_ACTIVE_SKU, 2, 2, 98, RESERVED_FULL, FIXED_INSTANT)))
                .thenReturn(BranchResult.of(
                        RESERVE_PARTIAL_ALLOWED,
                        new InventoryReserveResponse(
                                "resv-2", SEED_SCARCE_RESERVE_SKU, 10, 4, 0, RESERVED_PARTIAL, FIXED_INSTANT)))
                .thenThrow(new BranchBusinessException(
                        RESERVE_OUT_OF_STOCK,
                        "OUT_OF_STOCK",
                        "Insufficient stock",
                        Map.of("sku", SEED_OUT_OF_STOCK_SKU)));

        mockMvc.perform(post(INVENTORY_RESERVE)
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"sku": "SKU-HOT-001", "requestedQuantity": 2, "allowPartial": false, "customerId": "c1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_FULL.headerValue()))
                .andExpect(jsonPath("$.status").value("RESERVED_FULL"));

        mockMvc.perform(post(INVENTORY_RESERVE)
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"sku": "SKU-SCARCE-001", "requestedQuantity": 10, "allowPartial": true, "customerId": "c2"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_PARTIAL_ALLOWED.headerValue()))
                .andExpect(jsonPath("$.status").value("RESERVED_PARTIAL"));

        mockMvc.perform(post(INVENTORY_RESERVE)
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"sku": "SKU-OOS-001", "requestedQuantity": 2, "allowPartial": false, "customerId": "c3"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_OUT_OF_STOCK.headerValue()))
                .andExpect(jsonPath("$.branch").value(RESERVE_OUT_OF_STOCK.name()));
    }

    @Test
    void postInventoryReserveRejectsMalformedPayloadWith400ValidationError() throws Exception {
        mockMvc.perform(post(INVENTORY_RESERVE)
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"sku": "", "requestedQuantity": 0, "allowPartial": false}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    private static PriceQuoteResponse sampleQuote(
            ExecutionBranch branch,
            CustomerTier tier,
            String promoCode) {
        return new PriceQuoteResponse(
                "cust-1",
                tier,
                promoCode,
                branch,
                List.of(new QuoteLineBreakdown(
                        SEED_ACTIVE_SKU,
                        "Featured Product " + SEED_ACTIVE_SKU,
                        1,
                        new BigDecimal("79.99"),
                        new BigDecimal("79.99"),
                        ZERO,
                        new BigDecimal("79.99"))),
                new BigDecimal("79.99"),
                ZERO,
                ZERO,
                ZERO,
                STANDARD_SHIPPING_FEE,
                new BigDecimal("6.40"),
                new BigDecimal("94.38"),
                CURRENCY_USD,
                FIXED_INSTANT);
    }
}
