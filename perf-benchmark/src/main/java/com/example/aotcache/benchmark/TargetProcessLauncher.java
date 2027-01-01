package com.example.aotcache.benchmark;

import java.io.IOException;
import java.net.URI;

/**
 * Abstraction for preparing and starting a cold target server instance (either {@code store-app.jar} via
 * {@link ProcessBuilder} or a lightweight local HTTP server in unit tests).
 *
 * <p>Splitting {@link #prepare(BenchmarkConfig, boolean)} from {@link PreparedTarget#start()} ensures
 * ephemeral port allocation, temp directory creation, and command assembly occur <em>before</em>
 * {@code t0 = System.nanoTime()} so TTFR measures pure process launch and readiness latency.
 */
public interface TargetProcessLauncher {

    PreparedTarget prepare(BenchmarkConfig config, boolean aotCacheEnabled) throws IOException, InterruptedException;

    /**
     * Pre-allocated target instance ready to be launched immediately after {@code System.nanoTime()}.
     */
    interface PreparedTarget extends AutoCloseable {

        URI baseUri();

        TargetProcessHandle start() throws IOException;

        @Override
        default void close() {
        }
    }

    /**
     * Handle to a running target server instance with guaranteed cleanup semantics.
     */
    interface TargetProcessHandle extends AutoCloseable {

        URI baseUri();

        boolean isAlive();

        /**
         * Returns non-empty process stderr/stdout diagnostic output when available for startup failure messages.
         */
        default String diagnostics() {
            return "";
        }

        /**
         * Waits briefly for graceful exit after {@code /actuator/shutdown}, then forcibly terminates any
         * lingering process/resources.
         */
        @Override
        void close();
    }
}
