package com.example.aotcache.store.config;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the default UTC {@link Clock} bean for deterministic time-sensitive domain checks
 * (such as promo code validity windows and stock reservation expirations).
 */
@Configuration(proxyBeanMethods = false)
public class StoreTimeConfig {

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock storeSystemClock() {
        return Clock.systemUTC();
    }
}
