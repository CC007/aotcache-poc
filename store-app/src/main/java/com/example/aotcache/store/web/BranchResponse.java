package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ExecutionBranch;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Standardized factory for {@link ResponseEntity} instances carrying {@code X-Execution-Branch}.
 */
public enum BranchResponse {
    ; // no instance

    public static <T> ResponseEntity<T> of(BranchResult<T> result) {
        requireNonNull(result, "result");
        return of(result.branch(), result.body());
    }

    public static <T> ResponseEntity<T> of(ExecutionBranch branch, T body) {
        requireNonNull(branch, "branch");
        return status(HttpStatus.valueOf(branch.expectedHttpStatus()), branch, body);
    }

    public static <T> ResponseEntity<T> status(HttpStatus status, ExecutionBranch branch, T body) {
        requireNonNull(branch, "branch");
        return status(status, branch.headerValue(), body);
    }

    public static <T> ResponseEntity<T> status(HttpStatus status, String branchHeaderValue, T body) {
        requireNonNull(status, "status");
        requireNonNull(branchHeaderValue, "branchHeaderValue");
        return ResponseEntity.status(status)
                .header(EXECUTION_BRANCH, branchHeaderValue)
                .body(body);
    }
}
