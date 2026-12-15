package com.example.aotcache.store.config;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Coordinates write bursts across threads so SQLite single-writer mode never experiences
 * lock contention / SQLITE_BUSY under flash-sale load, while keeping transactional writes
 * deterministic across both H2 and SQLite.
 */
@Component
public class DatabaseWriteCoordinator {

    private final ReentrantLock writeLock = new ReentrantLock(true);

    public <T> T executeWrite(Supplier<T> action) {
        writeLock.lock();
        try {
            return action.get();
        } finally {
            writeLock.unlock();
        }
    }

    public void runWrite(Runnable action) {
        writeLock.lock();
        try {
            action.run();
        } finally {
            writeLock.unlock();
        }
    }
}
