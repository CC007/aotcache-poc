package com.example.aotcache.store.telemetry;

import com.example.aotcache.store.contract.BranchTelemetryResponse;
import com.example.aotcache.store.contract.ExecutionBranch;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class BranchTelemetryRegistry {

    private final EnumMap<ExecutionBranch, LongAdder> counters;

    public BranchTelemetryRegistry() {
        this.counters = new EnumMap<>(ExecutionBranch.class);
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            this.counters.put(branch, new LongAdder());
        }
    }

    public void record(ExecutionBranch branch) {
        LongAdder adder = counters.get(branch);
        if (adder != null) {
            adder.increment();
        }
    }

    public long count(ExecutionBranch branch) {
        LongAdder adder = counters.get(branch);
        return adder == null ? 0L : adder.sum();
    }

    public void reset() {
        for (LongAdder adder : counters.values()) {
            adder.reset();
        }
    }

    public Map<String, Long> snapshotCounts() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            long value = counters.get(branch).sum();
            if (value > 0L) {
                result.put(branch.name(), value);
            }
        }
        return result;
    }

    public Map<String, Long> snapshotAllCounts() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            result.put(branch.name(), counters.get(branch).sum());
        }
        return result;
    }

    public BranchTelemetryResponse snapshotReport() {
        Map<String, Long> counts = snapshotAllCounts();
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        Map<String, Double> ratios = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : counts.entrySet()) {
            double ratio = total == 0L ? 0.0 : ((double) entry.getValue()) / total;
            ratios.put(entry.getKey(), ratio);
        }
        return new BranchTelemetryResponse(total, counts, ratios);
    }

    public <T> ResponseEntity<T> respond(HttpStatus status, ExecutionBranch branch, T body) {
        record(branch);
        return ResponseEntity.status(status)
                .header(ExecutionBranch.HEADER_NAME, branch.name())
                .body(body);
    }

    public <T> ResponseEntity<T> respond(HttpStatus status, ExecutionBranch branch, HttpHeaders extraHeaders, T body) {
        record(branch);
        HttpHeaders headers = new HttpHeaders();
        if (extraHeaders != null) {
            headers.addAll(extraHeaders);
        }
        headers.set(ExecutionBranch.HEADER_NAME, branch.name());
        return new ResponseEntity<>(body, headers, status);
    }
}
