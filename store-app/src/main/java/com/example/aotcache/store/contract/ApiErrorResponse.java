package com.example.aotcache.store.contract;

import java.time.Instant;

public record ApiErrorResponse(
        int status,
        String error,
        String message,
        ExecutionBranch branch,
        Instant timestamp
) {
}
