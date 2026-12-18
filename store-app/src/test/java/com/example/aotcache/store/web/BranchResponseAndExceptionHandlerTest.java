package com.example.aotcache.store.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ExecutionBranch;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class BranchResponseAndExceptionHandlerTest {

    private final GlobalApiExceptionHandler handler = new GlobalApiExceptionHandler();

    @Test
    void branchResponseUtilityEnumPopulatesExpectedHttpStatusAndExecutionBranchHeader() {
        assertThat(BranchResponse.values()).isEmpty();

        ResponseEntity<Map<String, String>> okResponse = BranchResponse.of(
                BranchResult.of(ExecutionBranch.CATALOG_FAST_HOT_LIST, Map.of("mode", "hot")));
        assertThat(okResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(okResponse.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo("CATALOG_FAST_HOT_LIST");
        assertThat(okResponse.getBody()).containsEntry("mode", "hot");

        ResponseEntity<Map<String, String>> createdResponse = BranchResponse.of(
                ExecutionBranch.ORDER_CREATED_STANDARD,
                Map.of("orderId", "ORD-1"));
        assertThat(createdResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createdResponse.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo("ORDER_CREATED_STANDARD");
    }

    @Test
    void exceptionHandlerEmitsExecutionBranchHeaderForAll4xxBusinessBranches() {
        assertBranchExceptionResponse(
                ExecutionBranch.PRODUCT_NOT_FOUND,
                "PRODUCT_NOT_FOUND",
                "Product SKU-9999 not found",
                ApiPaths.productBySku("SKU-9999"),
                HttpStatus.NOT_FOUND,
                Map.of("sku", "SKU-9999"));

        assertBranchExceptionResponse(
                ExecutionBranch.QUOTE_PROMO_REJECTED,
                "PROMO_EXPIRED",
                "Promo code EXPIRED99 is expired",
                ApiPaths.PRICING_QUOTE,
                HttpStatus.UNPROCESSABLE_ENTITY,
                Map.of("promoCode", "EXPIRED99"));

        assertBranchExceptionResponse(
                ExecutionBranch.RESERVE_OUT_OF_STOCK,
                "OUT_OF_STOCK",
                "Insufficient stock to reserve SKU-OOS-001",
                ApiPaths.INVENTORY_RESERVE,
                HttpStatus.CONFLICT,
                Map.of("sku", "SKU-OOS-001"));

        assertBranchExceptionResponse(
                ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                "INSUFFICIENT_STOCK",
                "Order rejected due to stock exhaustion",
                ApiPaths.ORDERS,
                HttpStatus.CONFLICT,
                Map.of("sku", "SKU-OOS-001"));

        assertBranchExceptionResponse(
                ExecutionBranch.ORDER_VALIDATION_ERROR,
                "INVALID_PAYMENT_TOKEN",
                "Payment token must start with tok_",
                ApiPaths.ORDERS,
                HttpStatus.BAD_REQUEST,
                Map.of("paymentToken", "bad"));
    }

    @Test
    void badRequestOnOrdersEndpointAutomaticallyEmitsOrderValidationErrorBranch() {
        MockHttpServletRequest ordersRequest = new MockHttpServletRequest("POST", ApiPaths.ORDERS);
        ResponseEntity<ApiErrorResponse> orderError = handler.handleBadRequestException(
                new IllegalArgumentException("Quantity must be positive"),
                ordersRequest);

        assertThat(orderError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(orderError.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR.headerValue());
        assertThat(orderError.getBody()).isNotNull();
        assertThat(orderError.getBody().branch()).isEqualTo(ExecutionBranch.ORDER_VALIDATION_ERROR);
        assertThat(orderError.getBody().path()).isEqualTo(ApiPaths.ORDERS);

        MockHttpServletRequest catalogRequest = new MockHttpServletRequest("GET", ApiPaths.PRODUCTS);
        ResponseEntity<ApiErrorResponse> catalogError = handler.handleBadRequestException(
                new IllegalArgumentException("minPrice must be less than or equal to maxPrice"),
                catalogRequest);
        assertThat(catalogError.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(catalogError.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH)).isNull();
        assertThat(catalogError.getBody()).isNotNull();
        assertThat(catalogError.getBody().branch()).isNull();
    }

    @Test
    void noResourceFoundUnderProductsPathEmitsProductNotFoundBranch() {
        MockHttpServletRequest productMissRequest = new MockHttpServletRequest("GET", "/api/products/");
        ResponseEntity<ApiErrorResponse> productMiss = handler.handleNoResourceFound(
                new NoResourceFoundException(HttpMethod.GET, "api/products/"),
                productMissRequest);

        assertThat(productMiss.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(productMiss.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(ExecutionBranch.PRODUCT_NOT_FOUND.headerValue());
        assertThat(productMiss.getBody()).isNotNull();
        assertThat(productMiss.getBody().branch()).isEqualTo(ExecutionBranch.PRODUCT_NOT_FOUND);
    }

    private void assertBranchExceptionResponse(
            ExecutionBranch branch,
            String errorCode,
            String message,
            String path,
            HttpStatus expectedStatus,
            Map<String, String> details) {
        MockHttpServletRequest request = new MockHttpServletRequest(branch.httpMethod(), path);
        BranchBusinessException exception = new BranchBusinessException(branch, errorCode, message, details);

        ResponseEntity<ApiErrorResponse> response = handler.handleBranchBusinessException(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(expectedStatus);
        assertThat(response.getHeaders().getFirst(ApiHeaders.EXECUTION_BRANCH))
                .isEqualTo(branch.headerValue());

        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.errorCode()).isEqualTo(errorCode);
        assertThat(body.message()).isEqualTo(message);
        assertThat(body.status()).isEqualTo(expectedStatus.value());
        assertThat(body.path()).isEqualTo(path);
        assertThat(body.branch()).isEqualTo(branch);
        assertThat(body.timestamp()).isNotNull();
        assertThat(body.details()).isEqualTo(details);
    }
}
