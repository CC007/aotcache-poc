package com.example.aotcache.store.web;

import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ExecutionBranch;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;

/**
 * Business-rule exception associated with a deterministic {@link ExecutionBranch}
 * (such as {@code PRODUCT_NOT_FOUND}, {@code QUOTE_PROMO_REJECTED}, {@code RESERVE_OUT_OF_STOCK},
 * {@code ORDER_REJECTED_INSUFFICIENT_STOCK}, or {@code ORDER_VALIDATION_ERROR}).
 */
public class BranchBusinessException extends RuntimeException {

    private final ExecutionBranch branch;
    private final HttpStatus httpStatus;
    private final String errorCode;
    private final Map<String, String> details;

    public BranchBusinessException(ExecutionBranch branch, String errorCode, String message) {
        this(branch, errorCode, message, Map.of());
    }

    public BranchBusinessException(
            ExecutionBranch branch,
            String errorCode,
            String message,
            @Nullable Map<String, String> details) {
        this(
                branch,
                HttpStatus.valueOf(requireNonNull(branch, "branch").expectedHttpStatus()),
                errorCode,
                message,
                details);
    }

    public BranchBusinessException(
            ExecutionBranch branch,
            HttpStatus httpStatus,
            String errorCode,
            String message,
            @Nullable Map<String, String> details) {
        super(requireNonNull(message, "message"));
        this.branch = requireNonNull(branch, "branch");
        this.httpStatus = requireNonNull(httpStatus, "httpStatus");
        this.errorCode = requireNonNull(errorCode, "errorCode");
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public ExecutionBranch getBranch() {
        return branch;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Map<String, String> getDetails() {
        return details;
    }
}
