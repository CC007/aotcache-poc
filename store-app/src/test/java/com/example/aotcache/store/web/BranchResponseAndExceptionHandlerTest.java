package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static com.example.aotcache.contract.ApiPaths.ORDERS;
import static com.example.aotcache.contract.ApiPaths.PRICING_QUOTE;
import static com.example.aotcache.contract.ApiPaths.PRODUCTS;
import static com.example.aotcache.contract.ApiPaths.productBySku;
import static com.example.aotcache.contract.ExecutionBranch.CATALOG_FAST_HOT_LIST;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_VALIDATION_ERROR;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.contract.ExecutionBranch.QUOTE_PROMO_REJECTED;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.contract.ExecutionBranch;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class BranchResponseAndExceptionHandlerTest {

    private final GlobalApiExceptionHandler handler = new GlobalApiExceptionHandler();

    @Test
    void branchResponseZeroInstanceEnumBuildsOkResponseWithExecutionBranchHeader() {
        assertThat(BranchResponse.values()).isEmpty();

        var okResponse = BranchResponse.of(
                BranchResult.of(CATALOG_FAST_HOT_LIST, Map.of("mode", "hot")));

        assertThat(okResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(okResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo("CATALOG_FAST_HOT_LIST");
        assertThat(okResponse.getBody()).containsEntry("mode", "hot");
    }

    @Test
    void branchResponseBuildsCreatedResponseUsingBranchExpectedHttpStatus() {
        var createdResponse = BranchResponse.of(
                ORDER_CREATED_STANDARD,
                Map.of("orderId", "ORD-1"));

        assertThat(createdResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createdResponse.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo("ORDER_CREATED_STANDARD");
    }

    @Test
    void exceptionHandlerEmits404ProductNotFoundBranch() {
        assertBranchExceptionResponse(
                PRODUCT_NOT_FOUND,
                "PRODUCT_NOT_FOUND",
                "Product SKU-9999 not found",
                productBySku("SKU-9999"),
                HttpStatus.NOT_FOUND,
                Map.of("sku", "SKU-9999"));
    }

    @Test
    void exceptionHandlerEmits422QuotePromoRejectedBranch() {
        assertBranchExceptionResponse(
                QUOTE_PROMO_REJECTED,
                "PROMO_EXPIRED",
                "Promo code EXPIRED99 is expired",
                PRICING_QUOTE,
                HttpStatus.UNPROCESSABLE_ENTITY,
                Map.of("promoCode", "EXPIRED99"));
    }

    @Test
    void exceptionHandlerEmits409ReserveOutOfStockBranch() {
        assertBranchExceptionResponse(
                RESERVE_OUT_OF_STOCK,
                "OUT_OF_STOCK",
                "Insufficient stock to reserve SKU-OOS-001",
                INVENTORY_RESERVE,
                HttpStatus.CONFLICT,
                Map.of("sku", "SKU-OOS-001"));
    }

    @Test
    void exceptionHandlerEmits409OrderRejectedInsufficientStockBranch() {
        assertBranchExceptionResponse(
                ORDER_REJECTED_INSUFFICIENT_STOCK,
                "INSUFFICIENT_STOCK",
                "Order rejected due to stock exhaustion",
                ORDERS,
                HttpStatus.CONFLICT,
                Map.of("sku", "SKU-OOS-001"));
    }

    @Test
    void exceptionHandlerEmits400OrderValidationErrorBranch() {
        assertBranchExceptionResponse(
                ORDER_VALIDATION_ERROR,
                "INVALID_PAYMENT_TOKEN",
                "Payment token must start with tok_",
                ORDERS,
                HttpStatus.BAD_REQUEST,
                Map.of("paymentToken", "bad"));
    }

    @Test
    void badRequestOnOrdersEndpointAutomaticallyEmitsOrderValidationErrorBranch() {
        var ordersRequest = new MockHttpServletRequest("POST", ORDERS);

        var orderError = handler.handleBadRequestException(
                new IllegalArgumentException("Quantity must be positive"),
                ordersRequest);

        assertThat(orderError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(orderError.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(ORDER_VALIDATION_ERROR.headerValue());
        var orderErrorBody = requireNonNull(orderError.getBody());
        assertThat(orderErrorBody.branch()).isEqualTo(ORDER_VALIDATION_ERROR);
        assertThat(orderErrorBody.path()).isEqualTo(ORDERS);
    }

    @Test
    void badRequestOnCatalogEndpointOmitsExecutionBranchHeader() {
        var catalogRequest = new MockHttpServletRequest("GET", PRODUCTS);

        var catalogError = handler.handleBadRequestException(
                new IllegalArgumentException("minPrice must be less than or equal to maxPrice"),
                catalogRequest);

        assertThat(catalogError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(catalogError.getHeaders().getFirst(EXECUTION_BRANCH)).isNull();
        var catalogErrorBody = requireNonNull(catalogError.getBody());
        assertThat(catalogErrorBody.branch()).isNull();
    }

    @Test
    void noResourceFoundUnderProductsPathEmitsProductNotFoundBranch() {
        var productMissRequest = new MockHttpServletRequest("GET", "/api/products/");

        var productMiss = handler.handleNoResourceFound(
                new NoResourceFoundException(HttpMethod.GET, "api/products/"),
                productMissRequest);

        assertThat(productMiss.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(productMiss.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(PRODUCT_NOT_FOUND.headerValue());
        var productMissBody = requireNonNull(productMiss.getBody());
        assertThat(productMissBody.branch()).isEqualTo(PRODUCT_NOT_FOUND);
    }

    private void assertBranchExceptionResponse(
            ExecutionBranch branch,
            String errorCode,
            String message,
            String path,
            HttpStatus expectedStatus,
            Map<String, String> details) {
        var request = new MockHttpServletRequest(branch.httpMethod(), path);
        var exception = new BranchBusinessException(branch, errorCode, message, details);

        var response = handler.handleBranchBusinessException(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(expectedStatus);
        assertThat(response.getHeaders().getFirst(EXECUTION_BRANCH))
                .isEqualTo(branch.headerValue());

        var body = requireNonNull(response.getBody());
        assertThat(body.errorCode()).isEqualTo(errorCode);
        assertThat(body.message()).isEqualTo(message);
        assertThat(body.status()).isEqualTo(expectedStatus.value());
        assertThat(body.path()).isEqualTo(path);
        assertThat(body.branch()).isEqualTo(branch);
        assertThat(body.timestamp()).isNotNull();
        assertThat(body.details()).isEqualTo(details);
    }
}
