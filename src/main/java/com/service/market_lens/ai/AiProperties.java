package com.service.market_lens.ai;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/**
 * How the LLM is called ({@code marketlens.ai.*}). Which provider and model is Spring AI's own configuration
 * ({@code spring.ai.model.chat}, {@code spring.ai.anthropic.*}, {@code spring.ai.ollama.*}).
 *
 * @param maxAttempts       calls per request before giving up on invalid output (each retry gets the errors as feedback)
 * @param anthropicEffort   Claude's effort level, which replaces sampling temperature on current Claude models
 * @param ollamaTemperature sampling temperature for local models; low = stable, factual output
 */
@Validated
@ConfigurationProperties(prefix = "marketlens.ai")
public record AiProperties(
        @Min(1) @Max(5) int maxAttempts,
        @NotNull Effort anthropicEffort,
        @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal ollamaTemperature) {

    public enum Effort {
        LOW, MEDIUM, HIGH
    }
}
