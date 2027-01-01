package com.example.aotcache.store.service;

import static java.util.function.Predicate.not;

import java.util.Optional;

/** Normalization for optional request strings. */
enum NormalizedStrings {
    ; // no instance

    static Optional<String> normalizeOptional(String value) {
        return Optional.ofNullable(value).map(String::trim).filter(not(String::isEmpty));
    }
}
