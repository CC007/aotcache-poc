package com.example.aotcache.store.web;

import com.example.aotcache.contract.ApiErrorResponse;
import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ExecutionBranch;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Centralized API exception translator ensuring {@link ApiErrorResponse} payloads and
 * {@link ApiHeaders#EXECUTION_BRANCH} headers are consistently emitted across 4xx business branches.
 */
@RestControllerAdvice
public class GlobalApiExceptionHandler {

    @ExceptionHandler(BranchBusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBranchBusinessException(
            BranchBusinessException ex,
            HttpServletRequest request) {
        ExecutionBranch branch = ex.getBranch();
        HttpStatus status = HttpStatus.valueOf(branch.expectedHttpStatus());
        ApiErrorResponse body = new ApiErrorResponse(
                ex.getErrorCode(),
                ex.getMessage(),
                status.value(),
                resolvePath(request),
                branch,
                Instant.now(),
                ex.getDetails());
        return BranchResponse.status(status, branch, body);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpServletRequest request) {
        Map<String, String> details = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            details.putIfAbsent(
                    fieldError.getField(),
                    fieldError.getDefaultMessage() != null ? fieldError.getDefaultMessage() : "Invalid value");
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
            HttpServletRequest request) {
        Map<String, String> details = new LinkedHashMap<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            details.putIfAbsent(violation.getPropertyPath().toString(), violation.getMessage());
        }
        return buildBadRequestResponse(
                request,
                "VALIDATION_ERROR",
                "Request constraint validation failed",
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
            HttpServletRequest request) {
        String message = ex.getMessage() != null ? ex.getMessage() : "Malformed request";
        return buildBadRequestResponse(request, "BAD_REQUEST", message, Map.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResourceFound(
            NoResourceFoundException ex,
            HttpServletRequest request) {
        String path = resolvePath(request);
        if ("GET".equalsIgnoreCase(request.getMethod()) && path.startsWith(ApiPaths.PRODUCTS + "/")) {
            ExecutionBranch branch = ExecutionBranch.PRODUCT_NOT_FOUND;
            ApiErrorResponse body = new ApiErrorResponse(
                    "PRODUCT_NOT_FOUND",
                    "Product was not found",
                    HttpStatus.NOT_FOUND.value(),
                    path,
                    branch,
                    Instant.now(),
                    Map.of("sku", ""));
            return BranchResponse.status(HttpStatus.NOT_FOUND, branch, body);
        }
        ApiErrorResponse body = new ApiErrorResponse(
                "NOT_FOUND",
                ex.getMessage() != null ? ex.getMessage() : "Resource not found",
                HttpStatus.NOT_FOUND.value(),
                path,
                null,
                Instant.now(),
                Map.of());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    private ResponseEntity<ApiErrorResponse> buildBadRequestResponse(
            HttpServletRequest request,
            String errorCode,
            String message,
            Map<String, String> details) {
        String path = resolvePath(request);
        if ("POST".equalsIgnoreCase(request.getMethod()) && ApiPaths.ORDERS.equals(path)) {
            ExecutionBranch branch = ExecutionBranch.ORDER_VALIDATION_ERROR;
            ApiErrorResponse body = new ApiErrorResponse(
                    errorCode,
                    message,
                    HttpStatus.BAD_REQUEST.value(),
                    path,
                    branch,
                    Instant.now(),
                    details);
            return BranchResponse.status(HttpStatus.BAD_REQUEST, branch, body);
        }

        ApiErrorResponse body = new ApiErrorResponse(
                errorCode,
                message,
                HttpStatus.BAD_REQUEST.value(),
                path,
                null,
                Instant.now(),
                details);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    private static String resolvePath(HttpServletRequest request) {
        return request != null && request.getRequestURI() != null ? request.getRequestURI() : "";
    }
}
