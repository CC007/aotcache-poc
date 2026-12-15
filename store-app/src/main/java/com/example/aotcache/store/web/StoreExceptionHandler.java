package com.example.aotcache.store.web;

import com.example.aotcache.store.contract.ApiErrorResponse;
import com.example.aotcache.store.contract.ExecutionBranch;
import com.example.aotcache.store.service.BranchHttpException;
import com.example.aotcache.store.telemetry.BranchTelemetryRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class StoreExceptionHandler {

    private final BranchTelemetryRegistry telemetryRegistry;

    public StoreExceptionHandler(BranchTelemetryRegistry telemetryRegistry) {
        this.telemetryRegistry = telemetryRegistry;
    }

    @ExceptionHandler(BranchHttpException.class)
    public ResponseEntity<ApiErrorResponse> handleBranchException(BranchHttpException ex) {
        HttpStatus status = ex.status();
        ApiErrorResponse error = new ApiErrorResponse(
                status.value(),
                status.getReasonPhrase(),
                ex.getMessage(),
                ex.branch(),
                Instant.now()
        );
        return telemetryRegistry.respond(status, ex.branch(), error);
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadRequest(Exception ex, HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path != null && path.startsWith("/api/orders") && "POST".equalsIgnoreCase(request.getMethod())) {
            ExecutionBranch branch = ExecutionBranch.ORDER_VALIDATION_ERROR;
            ApiErrorResponse error = new ApiErrorResponse(
                    HttpStatus.BAD_REQUEST.value(),
                    HttpStatus.BAD_REQUEST.getReasonPhrase(),
                    ex.getMessage(),
                    branch,
                    Instant.now()
            );
            return telemetryRegistry.respond(HttpStatus.BAD_REQUEST, branch, error);
        }

        ApiErrorResponse error = new ApiErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                ex.getMessage(),
                null,
                Instant.now()
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }
}
