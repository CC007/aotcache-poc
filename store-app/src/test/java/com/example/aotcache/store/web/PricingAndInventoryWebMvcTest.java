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
import org.jspecify.annotations.Nullable;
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
    void pricingQuoteControllerEmitsAllFiveBranchesAndValidatesMalformedPayloads() throws Exception {
        when(pricingService.calculateQuote(any()))
                .thenReturn(BranchResult.of(QUOTE_STANDARD, sampleQuote(QUOTE_STANDARD, STANDARD, null)))
                .thenReturn(BranchResult.of(QUOTE_VIP_TIER, sampleQuote(QUOTE_VIP_TIER, VIP, null)))
                .thenReturn(BranchResult.of(QUOTE_PROMO_APPLIED, sampleQuote(QUOTE_PROMO_APPLIED, STANDARD, "FLASH10")))
                .thenReturn(BranchResult.of(QUOTE_BULK_DISCOUNT, sampleQuote(QUOTE_BULK_DISCOUNT, STANDARD, null)))
                .thenThrow(new BranchBusinessException(
                        QUOTE_PROMO_REJECTED,
                        "PROMO_EXPIRED",
                        "Promo code EXPIRED99 is expired",
                        Map.of("promoCode", "EXPIRED99")));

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

        // Bean Validation: empty items array -> 400 VALIDATION_ERROR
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

        // Bean Validation: blank SKU and non-positive quantity -> 400 VALIDATION_ERROR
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
    void inventoryControllerEmitsAllFiveBranchesAndValidatesMalformedPayloads() throws Exception {
        when(inventoryService.getInventoryStatus("SKU-HOT-001"))
                .thenReturn(BranchResult.of(
                        INVENTORY_IN_STOCK,
                        new InventoryStatusResponse("SKU-HOT-001", 120, 2, 25, false, FIXED_INSTANT)));
        when(inventoryService.getInventoryStatus("SKU-LOW-001"))
                .thenReturn(BranchResult.of(
                        INVENTORY_LOW_STOCK_ALERT,
                        new InventoryStatusResponse("SKU-LOW-001", 5, 1, 15, true, FIXED_INSTANT)));
        when(inventoryService.getInventoryStatus("SKU-MISSING-999"))
                .thenThrow(new BranchBusinessException(
                        PRODUCT_NOT_FOUND,
                        "PRODUCT_NOT_FOUND",
                        "Inventory record for SKU 'SKU-MISSING-999' was not found",
                        Map.of("sku", "SKU-MISSING-999")));

        mockMvc.perform(get(inventoryBySku("SKU-HOT-001")))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, INVENTORY_IN_STOCK.headerValue()))
                .andExpect(jsonPath("$.lowStockAlert").value(false));

        mockMvc.perform(get(inventoryBySku("SKU-LOW-001")))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, INVENTORY_LOW_STOCK_ALERT.headerValue()))
                .andExpect(jsonPath("$.lowStockAlert").value(true));

        mockMvc.perform(get(inventoryBySku("SKU-MISSING-999")))
                .andExpect(status().isNotFound())
                .andExpect(header().string(EXECUTION_BRANCH, PRODUCT_NOT_FOUND.headerValue()))
                .andExpect(jsonPath("$.branch").value(PRODUCT_NOT_FOUND.name()));

        when(inventoryService.reserveStock(any()))
                .thenReturn(BranchResult.of(
                        RESERVE_FULL,
                        new InventoryReserveResponse(
                                "resv-1", "SKU-HOT-001", 2, 2, 98, RESERVED_FULL, FIXED_INSTANT)))
                .thenReturn(BranchResult.of(
                        RESERVE_PARTIAL_ALLOWED,
                        new InventoryReserveResponse(
                                "resv-2", "SKU-SCARCE-001", 10, 4, 0, RESERVED_PARTIAL, FIXED_INSTANT)))
                .thenThrow(new BranchBusinessException(
                        RESERVE_OUT_OF_STOCK,
                        "OUT_OF_STOCK",
                        "Insufficient stock",
                        Map.of("sku", "SKU-OOS-001")));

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

        // Bean Validation: blank SKU and non-positive requestedQuantity -> 400 VALIDATION_ERROR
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
            @Nullable String promoCode) {
        return new PriceQuoteResponse(
                "cust-1",
                tier,
                promoCode,
                branch,
                List.of(new QuoteLineBreakdown(
                        "SKU-HOT-001",
                        "Featured Product SKU-HOT-001",
                        1,
                        new BigDecimal("79.99"),
                        new BigDecimal("79.99"),
                        new BigDecimal("0.00"),
                        new BigDecimal("79.99"))),
                new BigDecimal("79.99"),
                new BigDecimal("0.00"),
                new BigDecimal("0.00"),
                new BigDecimal("0.00"),
                new BigDecimal("7.99"),
                new BigDecimal("6.40"),
                new BigDecimal("94.38"),
                "USD",
                FIXED_INSTANT);
    }
}
