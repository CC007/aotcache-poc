package com.example.aotcache.store.web;

import com.example.aotcache.store.contract.InventoryReserveRequest;
import com.example.aotcache.store.contract.InventoryReserveResponse;
import com.example.aotcache.store.contract.InventoryStatusResponse;
import com.example.aotcache.store.service.BranchOutcome;
import com.example.aotcache.store.service.InventoryService;
import com.example.aotcache.store.telemetry.BranchTelemetryRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final InventoryService inventoryService;
    private final BranchTelemetryRegistry telemetryRegistry;

    public InventoryController(InventoryService inventoryService, BranchTelemetryRegistry telemetryRegistry) {
        this.inventoryService = inventoryService;
        this.telemetryRegistry = telemetryRegistry;
    }

    @GetMapping("/{sku}")
    public ResponseEntity<InventoryStatusResponse> getStock(@PathVariable("sku") String sku) {
        BranchOutcome<InventoryStatusResponse> outcome = inventoryService.getStockStatus(sku);
        return telemetryRegistry.respond(HttpStatus.OK, outcome.branch(), outcome.payload());
    }

    @PostMapping("/reserve")
    public ResponseEntity<InventoryReserveResponse> reserve(@RequestBody InventoryReserveRequest request) {
        BranchOutcome<InventoryReserveResponse> outcome = inventoryService.reserveStock(request);
        return telemetryRegistry.respond(HttpStatus.OK, outcome.branch(), outcome.payload());
    }
}
