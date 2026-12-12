package com.service.market_lens.cache;

import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Map;

/**
 * Cache settings ({@code marketlens.cache.*}).
 *
 * @param ttl time to live per cache name, e.g. {@code fundamentals: 24h}. Every declared {@link CacheSpec} needs an
 *            entry (checked at startup); every value must be positive.
 */
@Validated
@ConfigurationProperties(prefix = "marketlens.cache")
record CacheProperties(@NotEmpty Map<String, Duration> ttl) {

    CacheProperties {
        if (ttl != null) {
            ttl.forEach((name, duration) -> {
                if (duration == null || duration.isZero() || duration.isNegative()) {
                    throw new IllegalArgumentException("marketlens.cache.ttl." + name + " must be positive");
                }
            });
            ttl = Map.copyOf(ttl);
        }
    }
}
