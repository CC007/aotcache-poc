package com.example.aotcache.contract;

/**
 * Shared HTTP header constants across the AOTCache retail benchmark suite.
 */
public final class ApiHeaders {

    /**
     * Response header identifying the business execution branch exercised by a request.
     */
    public static final String EXECUTION_BRANCH = "X-Execution-Branch";

    /**
     * Request header supplying an idempotency token for safe order creation retries.
     */
    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private ApiHeaders() {
    }
}
