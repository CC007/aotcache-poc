package com.example.aotcache.store.service;

import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_IN_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
import static com.example.aotcache.contract.ExecutionBranch.PRODUCT_NOT_FOUND;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_FULL;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_FULL;
import static com.example.aotcache.contract.ReservationStatus.RESERVED_PARTIAL;
import static com.example.aotcache.store.domain.InventoryItemEntity.MAX_PARTIAL_RESERVATION_UNITS;
import static com.example.aotcache.store.service.InventoryService.RESERVATION_TTL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.aotcache.contract.InventoryReserveRequest;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.web.BranchBusinessException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@SuppressWarnings("NullAway.Init")
class InventoryServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-06-15T14:30:00Z");

    private InventoryRepository inventoryRepository;
    private InventoryService inventoryService;

    @BeforeEach
    void setUp() {
        inventoryRepository = mock(InventoryRepository.class);
        when(inventoryRepository.saveAndFlush(any(InventoryItemEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        inventoryService = new InventoryService(
                inventoryRepository,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    void getInventoryStatusEmitsInStockWhenAvailableExceedsThreshold() {
        var aboveThreshold = new InventoryItemEntity(
                "inv-1", "SKU-HEALTHY", 11, 2, 10, "WH-EAST", FIXED_NOW);
        when(inventoryRepository.findBySku("SKU-HEALTHY")).thenReturn(Optional.of(aboveThreshold));

        var healthyResult = inventoryService.getInventoryStatus("SKU-HEALTHY");
        assertThat(healthyResult.branch()).isEqualTo(INVENTORY_IN_STOCK);
        assertThat(healthyResult.body().lowStockAlert()).isFalse();
    }

    @Test
    void getInventoryStatusEmitsLowStockAlertAtExactThresholdBoundary() {
        var atThreshold = new InventoryItemEntity(
                "inv-2", "SKU-BOUNDARY", 10, 3, 10, "WH-WEST", FIXED_NOW);
        when(inventoryRepository.findBySku("SKU-BOUNDARY")).thenReturn(Optional.of(atThreshold));

        var alertResult = inventoryService.getInventoryStatus("SKU-BOUNDARY");
        assertThat(alertResult.branch()).isEqualTo(INVENTORY_LOW_STOCK_ALERT);
        assertThat(alertResult.body().lowStockAlert()).isTrue();
    }

    @Test
    void reserveStockFullBranchDecrementsAvailableIncrementsReservedAndFlushes() {
        var fullItem = new InventoryItemEntity(
                "inv-full", "SKU-FULL", 25, 3, 5, "WH-EAST", FIXED_NOW.minusSeconds(120));
        when(inventoryRepository.findBySku("SKU-FULL")).thenReturn(Optional.of(fullItem));

        var fullResult = inventoryService.reserveStock(
                new InventoryReserveRequest("SKU-FULL", 5, false, "cust-full"));

        assertThat(fullResult.branch()).isEqualTo(RESERVE_FULL);
        assertThat(fullResult.body().status()).isEqualTo(RESERVED_FULL);
        assertThat(fullResult.body().requestedQuantity()).isEqualTo(5);
        assertThat(fullResult.body().reservedQuantity()).isEqualTo(5);
        assertThat(fullResult.body().remainingAvailable()).isEqualTo(20);
        assertThat(fullResult.body().expiresAt()).isEqualTo(FIXED_NOW.plus(RESERVATION_TTL));
        assertThat(fullItem.getAvailableQuantity()).isEqualTo(20);
        assertThat(fullItem.getReservedQuantity()).isEqualTo(8);
        assertThat(fullItem.getUpdatedAt()).isEqualTo(FIXED_NOW);
        verify(inventoryRepository).saveAndFlush(fullItem);
    }

    @Test
    void reserveStockPartialBranchAllocatesRemainingUnitsForScarceItem() {
        var scarceItem = new InventoryItemEntity(
                "inv-scarce", "SKU-SCARCE", 4, 1, 10, "WH-EAST", FIXED_NOW.minusSeconds(60));
        when(inventoryRepository.findBySku("SKU-SCARCE")).thenReturn(Optional.of(scarceItem));

        var scarcePartial = inventoryService.reserveStock(
                new InventoryReserveRequest("SKU-SCARCE", 6, true, "cust-0"));

        assertThat(scarcePartial.branch()).isEqualTo(RESERVE_PARTIAL_ALLOWED);
        assertThat(scarcePartial.body().status()).isEqualTo(RESERVED_PARTIAL);
        assertThat(scarcePartial.body().reservedQuantity()).isEqualTo(4);
        assertThat(scarcePartial.body().remainingAvailable()).isZero();
        verify(inventoryRepository).saveAndFlush(scarceItem);
    }

    @Test
    void reserveStockPartialBranchRationsFlashPoolItemToMaxPartialUnits() {
        var poolItem = new InventoryItemEntity(
                "inv-pool", "SKU-POOL", 1_000, 0, 10, "WH-CENTRAL", FIXED_NOW.minusSeconds(60));
        when(inventoryRepository.findBySku("SKU-POOL")).thenReturn(Optional.of(poolItem));

        var partial = inventoryService.reserveStock(
                new InventoryReserveRequest("SKU-POOL", 2_000, true, "cust-1"));

        assertThat(partial.branch()).isEqualTo(RESERVE_PARTIAL_ALLOWED);
        assertThat(partial.body().status()).isEqualTo(RESERVED_PARTIAL);
        assertThat(partial.body().reservedQuantity()).isEqualTo(MAX_PARTIAL_RESERVATION_UNITS);
        assertThat(partial.body().remainingAvailable())
                .isEqualTo(1_000 - MAX_PARTIAL_RESERVATION_UNITS);
        assertThat(partial.body().expiresAt()).isEqualTo(FIXED_NOW.plus(RESERVATION_TTL));
        verify(inventoryRepository).saveAndFlush(poolItem);
    }

    @Test
    void reserveStockOutOfStockBranchRejectsWhenAllowPartialFalseWithoutMutatingEntity() {
        var insufficientItem = new InventoryItemEntity(
                "inv-short", "SKU-SHORT", 3, 2, 5, "WH-WEST", FIXED_NOW.minusSeconds(60));
        when(inventoryRepository.findBySku("SKU-SHORT")).thenReturn(Optional.of(insufficientItem));

        assertThatThrownBy(() -> inventoryService.reserveStock(
                new InventoryReserveRequest("SKU-SHORT", 5, false, "cust-strict")))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(RESERVE_OUT_OF_STOCK);
                    assertThat(ex.getErrorCode()).isEqualTo("OUT_OF_STOCK");
                });
        assertThat(insufficientItem.getAvailableQuantity()).isEqualTo(3);
        assertThat(insufficientItem.getReservedQuantity()).isEqualTo(2);
        verify(inventoryRepository, never()).saveAndFlush(any());
    }

    @Test
    void reserveStockOutOfStockBranchRejectsZeroStockEvenWhenAllowPartialTrue() {
        var zeroStockItem = new InventoryItemEntity(
                "inv-zero", "SKU-ZERO", 0, 10, 5, "WH-WEST", FIXED_NOW.minusSeconds(60));
        when(inventoryRepository.findBySku("SKU-ZERO")).thenReturn(Optional.of(zeroStockItem));

        assertThatThrownBy(() -> inventoryService.reserveStock(
                new InventoryReserveRequest("SKU-ZERO", 1, true, "cust-partial-zero")))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex -> {
                    assertThat(ex.getBranch()).isEqualTo(RESERVE_OUT_OF_STOCK);
                    assertThat(ex.getErrorCode()).isEqualTo("OUT_OF_STOCK");
                });
        assertThat(zeroStockItem.getAvailableQuantity()).isZero();
        assertThat(zeroStockItem.getReservedQuantity()).isEqualTo(10);
        verify(inventoryRepository, never()).saveAndFlush(any());
    }

    @Test
    void reserveStockRejectsNonPositiveRequestedQuantity() {
        assertThatThrownBy(() -> inventoryService.reserveStock(
                new InventoryReserveRequest("SKU-POOL", 0, false, "cust-1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void getInventoryStatusEmitsProductNotFoundForUnknownSku() {
        when(inventoryRepository.findBySku("SKU-MISSING")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> inventoryService.getInventoryStatus("SKU-MISSING"))
                .isInstanceOfSatisfying(BranchBusinessException.class, ex ->
                        assertThat(ex.getBranch()).isEqualTo(PRODUCT_NOT_FOUND));
    }
}
