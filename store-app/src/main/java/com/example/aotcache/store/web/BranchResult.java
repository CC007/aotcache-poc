package com.example.aotcache.store.web;

import com.example.aotcache.contract.ExecutionBranch;
import java.util.Objects;

/**
 * Service-layer result carrier pairing a response body with the {@link ExecutionBranch} executed.
 */
public record BranchResult<T>(ExecutionBranch branch, T body) {

    public BranchResult {
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(body, "body");
    }

    public static <T> BranchResult<T> of(ExecutionBranch branch, T body) {
        return new BranchResult<>(branch, body);
    }
}
