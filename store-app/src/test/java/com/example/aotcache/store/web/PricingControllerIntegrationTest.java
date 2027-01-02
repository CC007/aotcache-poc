package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiPaths.PRICING_QUOTE;
import static com.example.aotcache.contract.CustomerTier.STANDARD;
import static com.example.aotcache.contract.CustomerTier.VIP;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_BULK_DISCOUNT;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_APPLIED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_REJECTED;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_VIP_TIER;
import static com.example.aotcache.store.domain.ProductStatus.ACTIVE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.ExecutionBranch;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.PriceQuoteResponse;
import com.example.aotcache.contract.QuoteItemRequest;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.domain.PromoCodeEntity;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:pricing_it;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
@Import(PricingControllerIntegrationTest.FixedClockConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PricingControllerIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final String SKU = "QUOTE-SKU";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private ProductRepository products;
    @Autowired private PromoCodeRepository promos;
    @Autowired private TestRestTemplate http;
    @Autowired private MockMvc mockMvc;

    @BeforeAll
    void seedPricingFixtures() {
        products.saveAndFlush(new ProductEntity(
                "product-quote", SKU, "Quote item", "TEST", "Pricing fixture",
                new BigDecimal("50.00"), new BigDecimal("0.100"), 1, false,
                ACTIVE, List.of(), NOW));
        promos.saveAllAndFlush(List.of(
                promo("valid", "SAVE10", "10.00", "0.00", "2025-01-01T00:00:00Z", "2030-01-01T00:00:00Z"),
                promo("expired", "EXPIRED", "10.00", "0.00", "2023-01-01T00:00:00Z", "2024-01-01T00:00:00Z"),
                promo("minimum", "MINIMUM", "10.00", "500.00", "2025-01-01T00:00:00Z", "2030-01-01T00:00:00Z")));
    }

    private static PromoCodeEntity promo(String id, String code, String percent, String minimum, String start, String end) {
        return new PromoCodeEntity(id, code, "Test promotion", new BigDecimal(percent), BigDecimal.ZERO,
                new BigDecimal(minimum), true, Instant.parse(start), Instant.parse(end), 100, 0);
    }

    private static PriceQuoteRequest request(CustomerTier tier, String promo, int quantity) {
        return new PriceQuoteRequest("customer", tier, promo, List.of(new QuoteItemRequest(SKU, quantity)));
    }

    private ResponseEntity<PriceQuoteResponse> quote(CustomerTier tier, String promo, int quantity) {
        return http.postForEntity(PRICING_QUOTE, request(tier, promo, quantity), PriceQuoteResponse.class);
    }

    private static void assertQuote(ResponseEntity<PriceQuoteResponse> response, ExecutionBranch branch, String total) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH)).isEqualTo(branch.headerValue());
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().appliedBranch()).isEqualTo(branch);
        assertThat(response.getBody().grandTotal()).isEqualByComparingTo(total);
    }

    @Test
    void standardQuoteIncludesTaxAndShipping() {
        assertQuote(quote(STANDARD, null, 1), QUOTE_STANDARD, "61.99");
    }

    @Test
    void quoteWithMissingOptionalFieldsUsesStandardBranch() throws Exception {
        mockMvc.perform(post(PRICING_QUOTE).contentType(APPLICATION_JSON)
                        .content("{\"items\":[{\"sku\":\"QUOTE-SKU\",\"quantity\":1}]}"))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, QUOTE_STANDARD.headerValue()))
                .andExpect(jsonPath("$.appliedBranch").value(QUOTE_STANDARD.name()));
    }

    @Test
    void vipQuoteAppliesTierDiscountAndFreeShipping() {
        assertQuote(quote(VIP, null, 1), QUOTE_VIP_TIER, "48.60");
    }

    @Test
    void promotionQuoteAppliesDiscountBeforeTaxAndShipping() {
        assertQuote(quote(STANDARD, "save10", 1), QUOTE_PROMO_APPLIED, "56.59");
    }

    @Test
    void bulkQuoteAppliesQuantityDiscount() {
        assertQuote(quote(STANDARD, null, 5), QUOTE_BULK_DISCOUNT, "248.40");
    }

    @Test
    void promotionTakesPrecedenceOverBulkAndVip() {
        var response = quote(VIP, "SAVE10", 5);
        assertQuote(response, QUOTE_PROMO_APPLIED, "243.00");
        assertThat(response.getBody().tierDiscount()).isEqualByComparingTo("0.00");
        assertThat(response.getBody().bulkDiscountTotal()).isEqualByComparingTo("0.00");
    }

    @Test
    void bulkTakesPrecedenceOverVip() {
        var response = quote(VIP, null, 5);
        assertQuote(response, QUOTE_BULK_DISCOUNT, "248.40");
        assertThat(response.getBody().tierDiscount()).isEqualByComparingTo("0.00");
    }

    @Test
    void expiredPromotionIsRejectedEvenWhenBulkAndVipApply() {
        assertRejected("EXPIRED", VIP, 5, "PROMO_EXPIRED");
    }

    @Test
    void underMinimumPromotionIsRejected() {
        assertRejected("MINIMUM", STANDARD, 1, "PROMO_MIN_SPEND_NOT_MET");
    }

    @Test
    void unknownPromotionIsRejected() {
        assertRejected("UNKNOWN", STANDARD, 1, "PROMO_INVALID");
    }

    private void assertRejected(String code, CustomerTier tier, int quantity, String errorCode) {
        var response = http.postForEntity(PRICING_QUOTE, request(tier, code, quantity), ApiErrorResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH)).isEqualTo(QUOTE_PROMO_REJECTED.headerValue());
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().errorCode()).isEqualTo(errorCode);
        assertThat(response.getBody().branch()).isEqualTo(QUOTE_PROMO_REJECTED);
    }

    @Test
    void missingItemsAreRejected() throws Exception {
        assertItemsRejected("{}");
    }

    @Test
    void nullItemsAreRejected() throws Exception {
        assertItemsRejected("{\"items\":null}");
    }

    @Test
    void emptyItemsAreRejected() throws Exception {
        assertItemsRejected("{\"items\":[]}");
    }

    private void assertItemsRejected(String body) throws Exception {
        mockMvc.perform(post(PRICING_QUOTE).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Request payload validation failed"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value(PRICING_QUOTE))
                .andExpect(header().doesNotExist(EXECUTION_BRANCH))
                .andExpect(jsonPath("$.branch").doesNotExist())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.details.items").value("Quote request must contain at least one item"));
    }

    @Test
    void nullLineIsRejected() throws Exception {
        assertNestedItemRejected("{\"items\":[null]}", "items[0]", "must not be null");
    }

    @Test
    void combinedNestedViolationsAreReportedAtTheirIndexes() throws Exception {
        mockMvc.perform(post(PRICING_QUOTE).contentType(APPLICATION_JSON)
                        .content("{\"items\":[null,{\"sku\":\"\",\"quantity\":0}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details['items[0]']").value("must not be null"))
                .andExpect(jsonPath("$.details['items[1].sku']").value("Quote line item SKU must not be blank"))
                .andExpect(jsonPath("$.details['items[1].quantity']")
                        .value("Quote line item quantity must be positive"));
    }

    @Test
    void blankSkuIsRejected() throws Exception {
        assertNestedItemRejected("{\"items\":[{\"sku\":\"  \",\"quantity\":1}]}",
                "items[0].sku", "Quote line item SKU must not be blank");
    }

    @Test
    void missingSkuIsRejected() throws Exception {
        assertNestedItemRejected("{\"items\":[{\"quantity\":1}]}",
                "items[0].sku", "Quote line item SKU must not be blank");
    }

    @Test
    void zeroQuantityIsRejected() throws Exception {
        assertNestedItemRejected("{\"items\":[{\"sku\":\"QUOTE-SKU\",\"quantity\":0}]}",
                "items[0].quantity", "Quote line item quantity must be positive");
    }

    @Test
    void missingQuantityIsRejected() throws Exception {
        assertNestedItemRejected("{\"items\":[{\"sku\":\"QUOTE-SKU\"}]}",
                "items[0].quantity", "Quote line item quantity must be positive");
    }

    @Test
    void negativeQuantityInLaterItemIsRejected() throws Exception {
        assertNestedItemRejected("{\"items\":[{\"sku\":\"QUOTE-SKU\",\"quantity\":1},"
                        + "{\"sku\":\"QUOTE-SKU\",\"quantity\":-1}]}",
                "items[1].quantity", "Quote line item quantity must be positive");
    }

    private void assertNestedItemRejected(String body, String field, String message) throws Exception {
        mockMvc.perform(post(PRICING_QUOTE).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Request payload validation failed"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value(PRICING_QUOTE))
                .andExpect(header().doesNotExist(EXECUTION_BRANCH))
                .andExpect(jsonPath("$.branch").doesNotExist())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.details['" + field + "']").value(message));
    }
}
