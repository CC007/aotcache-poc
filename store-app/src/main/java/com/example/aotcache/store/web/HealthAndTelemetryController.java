package com.example.aotcache.store.web;

import com.example.aotcache.store.contract.BranchTelemetryResponse;
import com.example.aotcache.store.contract.HealthMetadataResponse;
import com.example.aotcache.store.service.BranchOutcome;
import com.example.aotcache.store.service.HealthMetadataService;
import com.example.aotcache.store.telemetry.BranchTelemetryRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HealthAndTelemetryController {

    private final HealthMetadataService healthMetadataService;
    private final BranchTelemetryRegistry telemetryRegistry;

    public HealthAndTelemetryController(
            HealthMetadataService healthMetadataService,
            BranchTelemetryRegistry telemetryRegistry
    ) {
        this.healthMetadataService = healthMetadataService;
        this.telemetryRegistry = telemetryRegistry;
    }

    @GetMapping("/health")
    public ResponseEntity<HealthMetadataResponse> health() {
        BranchOutcome<HealthMetadataResponse> outcome = healthMetadataService.getHealthMetadata();
        return telemetryRegistry.respond(HttpStatus.OK, outcome.branch(), outcome.payload());
    }

    @GetMapping("/telemetry/branches")
    public ResponseEntity<BranchTelemetryResponse> branchTelemetry() {
        return ResponseEntity.ok(telemetryRegistry.snapshotReport());
    }
}
