package com.example.aotcache.contract;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Shared Jackson {@link ObjectMapper} factory configured for Java 27 record DTOs,
 * ISO-8601 {@link java.time.Instant} timestamps, and exact {@link java.math.BigDecimal} precision.
 */
public final class ContractJsonMapper {

    private ContractJsonMapper() {
    }

    public static ObjectMapper shared() {
        return ContractJson.mapper();
    }

    public static ObjectMapper create() {
        return ContractJson.createObjectMapper();
    }
}
