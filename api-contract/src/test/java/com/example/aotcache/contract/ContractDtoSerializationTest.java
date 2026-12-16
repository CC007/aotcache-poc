package com.example.aotcache.contract;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ContractDtoSerializationTest {

    private final ObjectMapper mapper = ContractJsonMapper.shared();

    @Test
    void roundTripsCatalogDtosIncludingDiscontinuedReplacements() throws Exception {
        ProductSummaryResponse summary = new ProductSummaryResponse(
                "SKU-HOT-001",
                "Ultra Mechanical Keyboard",
                "PERIPHERALS",
                new BigDecimal("149.99"),
                ProductStatus.ACTIVE,
                true,
                98,
                42
        );
        CatalogPageResponse catalogPage = new CatalogPageResponse(
                List.of(summary),
                1L,
                "PERIPHERALS",
                new BigDecimal("100.00"),
                new BigDecimal("200.00"),
                ProductSort.PRICE_ASC,
                false
        );

        String catalogJson = mapper.writeValueAsString(catalogPage);
        CatalogPageResponse deserializedPage = mapper.readValue(catalogJson, CatalogPageResponse.class);
        assertThat(deserializedPage).isEqualTo(catalogPage);

        ProductDetailResponse discontinuedDetail = new ProductDetailResponse(
                "SKU-OLD-009",
                "Legacy Dock Gen1",
                "Discontinued USB-C dock",
                "ACCESSORIES",
                new BigDecimal("89.50"),
                ProductStatus.DISCONTINUED,
                false,
                15,
                0,
                false,
                List.of("SKU-DOCK-010", "SKU-DOCK-011")
        );
        String detailJson = mapper.writeValueAsString(discontinuedDetail);
        ProductDetailResponse deserializedDetail = mapper.readValue(detailJson, ProductDetailResponse.class);
        assertThat(deserializedDetail).isEqualTo(discontinuedDetail);
        assertThat(deserializedDetail.replacementSkus()).containsExactly("SKU-DOCK-010", "SKU-DOCK-011");
    }

    @Test
    void roundTripsPricingQuoteDtosWithExactBigDecimalAndInstantPrecision() throws Exception {
        QuoteItemRequest quoteItem = new QuoteItemRequest("SKU-HOT-001", 6);
        PriceQuoteRequest priceQuoteRequest = new PriceQuoteRequest(
                "cust-vip-42",
                CustomerTier.VIP,
                "FLASH10",
                List.of(quoteItem)
        );
        String priceReqJson = mapper.writeValueAsString(priceQuoteRequest);
        assertThat(mapper.readValue(priceReqJson, PriceQuoteRequest.class)).isEqualTo(priceQuoteRequest);
        assertThat(priceQuoteRequest.customerTier().isVipOrHigher()).isTrue();

        QuoteLineBreakdown lineBreakdown = new QuoteLineBreakdown(
                "SKU-HOT-001",
                "Ultra Mechanical Keyboard",
                6,
                new BigDecimal("150.00"),
                new BigDecimal("900.00"),
                new BigDecimal("45.00"),
                new BigDecimal("855.00")
        );

        PriceQuoteResponse priceQuoteResponse = new PriceQuoteResponse(
                "cust-vip-42",
                CustomerTier.VIP,
                "FLASH10",
                ExecutionBranch.QUOTE_PROMO_APPLIED,
                List.of(lineBreakdown),
                new BigDecimal("900.00"),
                new BigDecimal("42.75"),
                new BigDecimal("81.23"),
                new BigDecimal("45.00"),
                new BigDecimal("0.00"),
                new BigDecimal("58.48"),
                new BigDecimal("789.50"),
                "USD",
                Instant.parse("2026-06-12T10:15:30.123456789Z")
        );
        String priceRespJson = mapper.writeValueAsString(priceQuoteResponse);
        assertThat(priceRespJson).contains("2026-06-12T10:15:30.123456789Z");
        PriceQuoteResponse roundTrippedPriceResp = mapper.readValue(priceRespJson, PriceQuoteResponse.class);
        assertThat(roundTrippedPriceResp).isEqualTo(priceQuoteResponse);
        assertThat(roundTrippedPriceResp.grandTotal()).isEqualByComparingTo("789.50");

        QuoteRequest legacyRequest = new QuoteRequest(
                "cust-vip-42",
                CustomerTier.VIP,
                "FLASH10",
                List.of(new QuoteLineItemRequest("SKU-HOT-001", 6))
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(legacyRequest), QuoteRequest.class))
                .isEqualTo(legacyRequest);

        QuoteResponse legacyResponse = new QuoteResponse(
                "cust-vip-42",
                CustomerTier.VIP,
                "FLASH10",
                List.of(lineBreakdown),
                new BigDecimal("900.00"),
                new BigDecimal("42.75"),
                new BigDecimal("81.23"),
                new BigDecimal("45.00"),
                new BigDecimal("0.00"),
                new BigDecimal("58.48"),
                new BigDecimal("789.50"),
                "USD",
                Instant.parse("2026-06-12T10:15:30Z")
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(legacyResponse), QuoteResponse.class))
                .isEqualTo(legacyResponse);
    }

    @Test
    void roundTripsInventoryStatusAndReserveDtos() throws Exception {
        InventoryStatusResponse status = new InventoryStatusResponse(
                "SKU-FLASH-77",
                4,
                11,
                5,
                true,
                Instant.parse("2026-06-12T10:20:00Z")
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(status), InventoryStatusResponse.class))
                .isEqualTo(status);

        InventoryReserveRequest reserveRequest = new InventoryReserveRequest(
                "SKU-FLASH-77",
                6,
                true,
                "cust-101"
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(reserveRequest), InventoryReserveRequest.class))
                .isEqualTo(reserveRequest);

        InventoryReserveResponse reserveResponse = new InventoryReserveResponse(
                "resv-9001",
                "SKU-FLASH-77",
                6,
                4,
                0,
                ReservationStatus.RESERVED_PARTIAL,
                Instant.parse("2026-06-12T10:35:00Z")
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(reserveResponse), InventoryReserveResponse.class))
                .isEqualTo(reserveResponse);
    }

    @Test
    void roundTripsOrderCreateAndDetailDtos() throws Exception {
        OrderItemRequest item = new OrderItemRequest("SKU-HOT-001", 2);
        CreateOrderRequest createOrderRequest = new CreateOrderRequest(
                "cust-plat-7",
                CustomerTier.PLATINUM,
                "SUMMER20",
                "tok_live_valid_999",
                true,
                List.of(item)
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(createOrderRequest), CreateOrderRequest.class))
                .isEqualTo(createOrderRequest);

        OrderCreateRequest legacyCreateRequest = new OrderCreateRequest(
                "cust-plat-7",
                CustomerTier.PLATINUM,
                "SUMMER20",
                "tok_live_valid_999",
                true,
                List.of(item)
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(legacyCreateRequest), OrderCreateRequest.class))
                .isEqualTo(legacyCreateRequest);

        OrderResponse orderResponse = new OrderResponse(
                "ord-2026-0001",
                "idem-abc-123",
                false,
                "cust-plat-7",
                CustomerTier.PLATINUM,
                OrderStatus.EXPEDITED_VIP,
                true,
                320,
                List.of(new OrderLineResponse(
                        "SKU-HOT-001",
                        "Ultra Mechanical Keyboard",
                        2,
                        new BigDecimal("149.99"),
                        new BigDecimal("299.98")
                )),
                new BigDecimal("299.98"),
                new BigDecimal("45.00"),
                new BigDecimal("0.00"),
                new BigDecimal("20.40"),
                new BigDecimal("275.38"),
                Instant.parse("2026-06-12T10:40:00Z")
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(orderResponse), OrderResponse.class))
                .isEqualTo(orderResponse);
    }

    @Test
    void roundTripsApiErrorAndHealthMetadataDtosAndHandlesNullCollections() throws Exception {
        ApiErrorResponse errorResponse = new ApiErrorResponse(
                "PROMO_EXPIRED",
                "Promo code EXPIRED99 is no longer active",
                422,
                ApiHeaders.PRICING_QUOTE_PATH,
                ExecutionBranch.QUOTE_PROMO_REJECTED,
                Instant.parse("2026-06-12T10:45:00Z"),
                Map.of("promoCode", "EXPIRED99")
        );
        assertThat(mapper.readValue(mapper.writeValueAsString(errorResponse), ApiErrorResponse.class))
                .isEqualTo(errorResponse);

        HealthMetadataResponse health = new HealthMetadataResponse(
                "UP",
                1_781_260_000_000L,
                987_654_321_000L,
                1_781_260_000_420L,
                "27",
                true,
                List.of("-XX:AOTCache=/workspace/integration-tests/build/aot/store-app.aot")
        );
        String healthJson = mapper.writeValueAsString(health);
        assertThat(healthJson).doesNotContain("databaseEngine");
        assertThat(healthJson).doesNotContain("databaseFilePath");
        assertThat(mapper.readValue(healthJson, HealthMetadataResponse.class)).isEqualTo(health);

        assertThat(new PriceQuoteRequest("c1", CustomerTier.STANDARD, null, null).items()).isEmpty();
        assertThat(new CreateOrderRequest("c1", CustomerTier.STANDARD, null, "tok", false, null).items()).isEmpty();
        assertThat(new ApiErrorResponse("ERR", "msg", 400, "/api/orders", ExecutionBranch.ORDER_VALIDATION_ERROR,
                Instant.EPOCH, null).details()).isEmpty();
    }
}
