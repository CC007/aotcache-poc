package com.example.aotcache.store.web;

import static java.util.Objects.requireNonNull;

import com.example.aotcache.contract.ExecutionBranch;

/**
 * Service-layer result carrier pairing a response body with the {@link ExecutionBranch} executed.
 */
public record BranchResult<T>(ExecutionBranch branch, T body) {

    public BranchResult {
        requireNonNull(branch, "branch");
        requireNonNull(body, "body");
    }

    public static <T> BranchResult<T> of(ExecutionBranch branch, T body) {
        return new BranchResult<>(branch, body);
    }
}
