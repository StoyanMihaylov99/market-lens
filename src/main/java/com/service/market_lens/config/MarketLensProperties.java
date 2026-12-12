package com.service.market_lens.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Type-safe view of the {@code marketlens.*} settings in {@code application.yaml}.
 * <p>
 * Validated at startup: an invalid value stops the app with a clear error instead of failing later at runtime.
 * API keys are optional at startup so the app (and CI) can run without secrets; the components that need a key
 * check it when they are used. LLM settings are Spring AI's own ({@code spring.ai.*}) plus {@code marketlens.ai}
 * ({@link com.service.market_lens.ai.AiProperties}, owned by the {@code ai} feature); cache TTLs are
 * {@code marketlens.cache.*}, owned by the {@code cache} package.
 */
@Validated
@ConfigurationProperties(prefix = "marketlens")
public record MarketLensProperties(
        @Valid @NotNull MarketData marketData) {

    public record MarketData(@NotBlank String provider, String apiKey) {
        @Override
        public String toString() {
            return "MarketData[provider=" + provider + ", apiKey=" + mask(apiKey) + "]";
        }
    }

    /** Records print all fields in toString(); never let a secret end up in logs. */
    private static String mask(String secret) {
        return (secret == null || secret.isBlank()) ? "<not set>" : "****";
    }
}
