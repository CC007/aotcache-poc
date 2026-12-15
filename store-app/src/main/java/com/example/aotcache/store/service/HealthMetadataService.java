package com.example.aotcache.store.service;

import com.example.aotcache.store.config.StoreRuntimeMetadata;
import com.example.aotcache.store.contract.ExecutionBranch;
import com.example.aotcache.store.contract.HealthMetadataResponse;
import com.example.aotcache.store.contract.HealthMetadataResponse.SeededCounts;
import com.example.aotcache.store.persistence.InventoryRepository;
import com.example.aotcache.store.persistence.OrderRepository;
import com.example.aotcache.store.persistence.ProductRepository;
import com.example.aotcache.store.persistence.PromoCodeRepository;
import com.example.aotcache.store.telemetry.BranchTelemetryRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HealthMetadataService {

    private final StoreRuntimeMetadata runtimeMetadata;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final OrderRepository orderRepository;
    private final BranchTelemetryRegistry telemetryRegistry;

    public HealthMetadataService(
            StoreRuntimeMetadata runtimeMetadata,
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            PromoCodeRepository promoCodeRepository,
            OrderRepository orderRepository,
            BranchTelemetryRegistry telemetryRegistry
    ) {
        this.runtimeMetadata = runtimeMetadata;
        this.productRepository = productRepository;
        this.inventoryRepository = inventoryRepository;
        this.promoCodeRepository = promoCodeRepository;
        this.orderRepository = orderRepository;
        this.telemetryRegistry = telemetryRegistry;
    }

    @Transactional(readOnly = true)
    public BranchOutcome<HealthMetadataResponse> getHealthMetadata() {
        SeededCounts counts = new SeededCounts(
                productRepository.count(),
                inventoryRepository.count(),
                promoCodeRepository.count(),
                orderRepository.count()
        );

        ExecutionBranch branch = ExecutionBranch.HEALTH_READY;
        HealthMetadataResponse response = new HealthMetadataResponse(
                "UP",
                runtimeMetadata.startedAt(),
                runtimeMetadata.startedAtEpochMs(),
                runtimeMetadata.startedAtNanos(),
                runtimeMetadata.uptimeMs(),
                runtimeMetadata.databaseEngine(),
                runtimeMetadata.databaseDirectory().toString(),
                runtimeMetadata.databaseFilePath().toString(),
                counts,
                runtimeMetadata.jvmAotFlags(),
                runtimeMetadata.jvmInputArguments(),
                telemetryRegistry.snapshotCounts(),
                branch
        );
        return new BranchOutcome<>(branch, response);
    }
}
