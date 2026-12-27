package com.example.aotcache.store.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:inventory_concurrency;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.jpa.hibernate.ddl-auto=create-drop"
})
class InventoryConcurrencyIntegrationTest {

    @Autowired private InventoryRepository inventory;
    @Autowired private TransactionTemplate transactions;

    @Test
    void staleConcurrentUpdatesCannotOverAllocateStock() throws Exception {
        inventory.saveAndFlush(new InventoryItemEntity("race", "RACE", 5, 0, 1, "WH", Instant.now()));
        var bothRead = new CountDownLatch(2);
        var proceed = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> tryReserve(bothRead, proceed));
            var second = executor.submit(() -> tryReserve(bothRead, proceed));
            try {
                assertThat(bothRead.await(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                proceed.countDown();
            }
            assertThat(first.get(15, TimeUnit.SECONDS)).isNotEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        var item = inventory.findBySku("RACE").orElseThrow();
        assertThat(item.getAvailableQuantity()).isEqualTo(1);
        assertThat(item.getReservedQuantity()).isEqualTo(4);
    }

    private boolean tryReserve(CountDownLatch bothRead, CountDownLatch proceed) {
        try {
            transactions.executeWithoutResult(status -> {
                var item = inventory.findBySku("RACE").orElseThrow();
                bothRead.countDown();
                try {
                    if (!proceed.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrent read");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                item.reserveUpTo(4, false, Instant.now());
                inventory.saveAndFlush(item);
            });
            return true;
        } catch (OptimisticLockingFailureException ex) {
            return false;
        }
    }
}
