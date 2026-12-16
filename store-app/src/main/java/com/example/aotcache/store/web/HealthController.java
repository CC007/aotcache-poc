package com.example.aotcache.store.web;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.store.service.HealthService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lightweight readiness and runtime metadata probe endpoint ({@code GET /api/health})
 * polled by standalone integration tests and cold-start TTFR benchmarks.
 */
@RestController
public class HealthController {

    private final HealthService healthService;

    public HealthController(HealthService healthService) {
        this.healthService = healthService;
    }

    @GetMapping(ApiHeaders.HEALTH_PATH)
    public ResponseEntity<HealthMetadataResponse> health() {
        HealthMetadataResponse metadata = healthService.checkHealth();
        HttpStatus status = "UP".equals(metadata.status()) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(metadata);
    }
}
