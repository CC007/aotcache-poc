package com.example.aotcache.store.web;

import com.example.aotcache.contract.ExecutionBranch;
import java.util.Map;
import java.util.Objects;

/**
 * Business-rule exception associated with a deterministic {@link ExecutionBranch}
 * (such as {@code PRODUCT_NOT_FOUND}, {@code QUOTE_PROMO_REJECTED}, {@code RESERVE_OUT_OF_STOCK},
 * {@code ORDER_REJECTED_INSUFFICIENT_STOCK}, or {@code ORDER_VALIDATION_ERROR}).
 */
public class BranchBusinessException extends RuntimeException {

    private final ExecutionBranch branch;
    private final String errorCode;
    private final Map<String, String> details;

    public BranchBusinessException(ExecutionBranch branch, String errorCode, String message) {
        this(branch, errorCode, message, Map.of());
    }

    public BranchBusinessException(
            ExecutionBranch branch,
            String errorCode,
            String message,
            Map<String, String> details) {
        super(Objects.requireNonNull(message, "message"));
        this.branch = Objects.requireNonNull(branch, "branch");
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public ExecutionBranch getBranch() {
        return branch;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Map<String, String> getDetails() {
        return details;
    }
}
