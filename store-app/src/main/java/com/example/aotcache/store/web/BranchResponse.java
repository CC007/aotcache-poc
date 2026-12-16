package com.example.aotcache.store.web;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ExecutionBranch;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Standardized factory for {@link ResponseEntity} instances carrying {@link ApiHeaders#EXECUTION_BRANCH}.
 */
public final class BranchResponse {

    private BranchResponse() {
    }

    public static <T> ResponseEntity<T> of(BranchResult<T> result) {
        Objects.requireNonNull(result, "result");
        return of(result.branch(), result.body());
    }

    public static <T> ResponseEntity<T> of(ExecutionBranch branch, T body) {
        Objects.requireNonNull(branch, "branch");
        return status(HttpStatus.valueOf(branch.expectedHttpStatus()), branch, body);
    }

    public static <T> ResponseEntity<T> ok(ExecutionBranch branch, T body) {
        return status(HttpStatus.OK, branch, body);
    }

    public static <T> ResponseEntity<T> status(HttpStatus status, ExecutionBranch branch, T body) {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(branch, "branch");
        return ResponseEntity.status(status)
                .header(ApiHeaders.EXECUTION_BRANCH, branch.headerValue())
                .body(body);
    }
}
