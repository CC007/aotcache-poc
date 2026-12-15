package com.example.aotcache.store.contract;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record HealthMetadataResponse(
        String status,
        Instant startedAt,
        long startedAtEpochMs,
        long startedAtNanos,
        long uptimeMs,
        DatabaseEngine databaseEngine,
        String databaseDirectory,
        String databaseFilePath,
        SeededCounts seededCounts,
        List<String> jvmAotFlags,
        List<String> jvmInputArguments,
        Map<String, Long> branchTelemetry,
        ExecutionBranch branch
) {
    public record SeededCounts(
            long products,
            long inventoryItems,
            long promoCodes,
            long orders
    ) {
    }
}
