package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.ORDERS;
import static com.example.aotcache.contract.ApiPaths.PRODUCTS;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_VALIDATION_ERROR;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.store.web.OrderController.ORDER_NOT_FOUND_BRANCH;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Centralized API exception translator ensuring {@link ApiErrorResponse} payloads and
 * {@link ApiHeaders#EXECUTION_BRANCH} headers are consistently emitted across 4xx business branches.
 */
@RestControllerAdvice
public class GlobalApiExceptionHandler {

    private static final String INVENTORY_PREFIX = "/api/inventory/";

    @ExceptionHandler(BranchBusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBranchBusinessException(
            BranchBusinessException ex,
            @Nullable HttpServletRequest request) {
        var branch = ex.getBranch();
        var status = ex.getHttpStatus();
        var exMessage = ex.getMessage() != null ? ex.getMessage() : "Business error";
        var body = new ApiErrorResponse(
                ex.getErrorCode(),
                exMessage,
                status.value(),
                resolvePath(request),
                branch,
                Instant.now(),
                ex.getDetails());
        return BranchResponse.status(status, branch, body);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<ApiErrorResponse> handleBindAndMethodArgumentNotValid(
            BindException ex,
            @Nullable HttpServletRequest request) {
        var details = new LinkedHashMap<String, String>();
        for (var fieldError : ex.getBindingResult().getFieldErrors()) {
            var defaultMessage = fieldError.getDefaultMessage();
            details.putIfAbsent(
                    fieldError.getField(),
                    defaultMessage != null ? defaultMessage : "Invalid value");
        }
        return buildBadRequestResponse(
                request,
                "VALIDATION_ERROR",
                "Request payload validation failed",
                details);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
            ConstraintViolationException ex,
            @Nullable HttpServletRequest request) {
        var details = new LinkedHashMap<String, String>();
        for (var violation : ex.getConstraintViolations()) {
            var msg = violation.getMessage();
            details.putIfAbsent(
                    violation.getPropertyPath().toString(),
                    msg != null ? msg : "Constraint violation");
        }
        return buildBadRequestResponse(
                request,
                "VALIDATION_ERROR",
                "Request constraint validation failed",
                details);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleHandlerMethodValidation(
            HandlerMethodValidationException ex,
            @Nullable HttpServletRequest request) {
        var details = new LinkedHashMap<String, String>();
        for (var result : ex.getParameterValidationResults()) {
            var paramName = result.getMethodParameter().getParameterName();
            var key = paramName != null ? paramName : "parameter";
            for (var error : result.getResolvableErrors()) {
                var defaultMessage = error.getDefaultMessage();
                details.putIfAbsent(
                        key,
                        defaultMessage != null ? defaultMessage : "Invalid value");
            }
        }
        return buildBadRequestResponse(
                request,
                "VALIDATION_ERROR",
                "Request parameter validation failed",
                details);
    }

    @ExceptionHandler({
        MethodArgumentTypeMismatchException.class,
        HttpMessageNotReadableException.class,
        MissingServletRequestParameterException.class,
        MissingRequestHeaderException.class,
        IllegalArgumentException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadRequestException(
            Exception ex,
            @Nullable HttpServletRequest request) {
        var message = ex.getMessage() != null ? ex.getMessage() : "Malformed request";
        return buildBadRequestResponse(request, "BAD_REQUEST", message, Map.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResourceFound(
            NoResourceFoundException ex,
            @Nullable HttpServletRequest request) {
        var path = resolvePath(request);
        var method = request != null ? request.getMethod() : null;
        if ("GET".equalsIgnoreCase(method)
                && (path.startsWith(PRODUCTS + "/") || path.startsWith(INVENTORY_PREFIX))) {
            var body = new ApiErrorResponse(
                    "PRODUCT_NOT_FOUND",
                    "Product was not found",
                    HttpStatus.NOT_FOUND.value(),
                    path,
                    PRODUCT_NOT_FOUND,
                    Instant.now(),
                    Map.of("sku", ""));
            return BranchResponse.status(HttpStatus.NOT_FOUND, PRODUCT_NOT_FOUND, body);
        }
        if ("GET".equalsIgnoreCase(method) && path.startsWith(ORDERS + "/")) {
            var body = new ApiErrorResponse(
                    ORDER_NOT_FOUND_BRANCH,
                    "Order was not found",
                    HttpStatus.NOT_FOUND.value(),
                    path,
                    null,
                    Instant.now(),
                    Map.of("orderId", ""));
            return BranchResponse.status(HttpStatus.NOT_FOUND, ORDER_NOT_FOUND_BRANCH, body);
        }
        var exMsg = ex.getMessage();
        var body = new ApiErrorResponse(
                "NOT_FOUND",
                exMsg != null ? exMsg : "Resource not found",
                HttpStatus.NOT_FOUND.value(),
                path,
                null,
                Instant.now(),
                Map.of());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    private ResponseEntity<ApiErrorResponse> buildBadRequestResponse(
            @Nullable HttpServletRequest request,
            String errorCode,
            String message,
            Map<String, String> details) {
        var path = resolvePath(request);
        if (request != null
                && "POST".equalsIgnoreCase(request.getMethod())
                && ORDERS.equals(path)) {
            var body = new ApiErrorResponse(
                    errorCode,
                    message,
                    HttpStatus.BAD_REQUEST.value(),
                    path,
                    ORDER_VALIDATION_ERROR,
                    Instant.now(),
                    details);
            return BranchResponse.status(HttpStatus.BAD_REQUEST, ORDER_VALIDATION_ERROR, body);
        }

        var body = new ApiErrorResponse(
                errorCode,
                message,
                HttpStatus.BAD_REQUEST.value(),
                path,
                null,
                Instant.now(),
                details);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    private static String resolvePath(@Nullable HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        var uri = request.getRequestURI();
        return uri != null ? uri : "";
    }
}
