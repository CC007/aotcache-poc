package com.example.aotcache.store.service;

import static com.example.aotcache.store.service.NormalizedStrings.normalizeOptional;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NormalizedStringsTest {
    @Test
    void normalizesMissingAndBlankValues() {
        assertThat(normalizeOptional(null)).isEmpty();
        assertThat(normalizeOptional(" \t ")).isEmpty();
    }

    @Test
    void trimsNonBlankValues() {
        assertThat(normalizeOptional("  SKU  ")).contains("SKU");
    }
}
