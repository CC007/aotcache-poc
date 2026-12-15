package com.example.aotcache.store.service;

import com.example.aotcache.store.contract.ExecutionBranch;

public record BranchOutcome<T>(
        ExecutionBranch branch,
        T payload
) {
}
