package com.example.aotcache.contract;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Shared Jackson {@link ObjectMapper} factory configured consistently for wire DTOs.
 */
public final class ContractObjectMapper {

    private static final ObjectMapper SHARED_INSTANCE = create();

    private ContractObjectMapper() {
    }

    /**
     * Creates a fresh {@link ObjectMapper} configured with {@link JavaTimeModule},
     * ISO-8601 instant formatting, BigDecimal precision preservation, and forward-compatible
     * unknown-property handling.
     */
    public static ObjectMapper create() {
        return JsonMapper.builder()
                .addModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .build();
    }

    /**
     * Returns a thread-safe shared {@link ObjectMapper} instance for wire serialization/deserialization.
     */
    public static ObjectMapper shared() {
        return SHARED_INSTANCE;
    }
}
