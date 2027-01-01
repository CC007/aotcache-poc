package com.example.aotcache.store.service;

import static java.util.function.Predicate.not;

import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Normalization for optional request strings. */
enum NormalizedStrings {
    ; // no instance

    static Optional<String> normalizeOptional(@Nullable String value) {
        return Optional.ofNullable(value).map(String::trim).filter(not(String::isEmpty));
    }
}
