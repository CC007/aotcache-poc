package com.example.aotcache.store.contract;

import java.util.Map;

public record BranchTelemetryResponse(
        long totalRequests,
        Map<String, Long> counts,
        Map<String, Double> ratios
) {
}
