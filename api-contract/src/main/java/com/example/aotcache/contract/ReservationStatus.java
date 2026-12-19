package com.example.aotcache.contract;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Outcome status of an inventory flash-reservation attempt.
 */
public enum ReservationStatus {

    RESERVED_FULL,
    RESERVED_PARTIAL,
    OUT_OF_STOCK;

    @JsonCreator
    public static ReservationStatus fromString(@Nullable String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("ReservationStatus must not be null or blank");
        }
        return ReservationStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
