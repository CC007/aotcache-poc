package com.example.aotcache.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RuntimeIsolationTest {
    @Test
    void testRuntimeDoesNotIncludeSpringOrJpa() {
        var loader = getClass().getClassLoader();
        assertThat(loader.getResource("org/springframework/boot/SpringApplication.class")).isNull();
        assertThat(loader.getResource("jakarta/persistence/Entity.class")).isNull();
    }
}
