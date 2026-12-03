package com.service.market_lens.metrics;

import org.jspecify.annotations.Nullable;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic snapshot of the broad market, built by {@link MarketContextEngine#summarize}. The LLM may refer to
 * these labels but never derives them.
 *
 * @param indices           the indices that had data, in configuration order
 * @param unavailable       symbols of configured indices whose data could not be fetched (partial context)
 * @param overallTrend      the trend of a strict majority of the classified indices; {@link Trend#SIDEWAYS} when there
 *                          is no majority (mixed signals); {@code null} when no index could be classified
 * @param overallVolatility median level of the classified indices, a tie resolved to the higher (more cautious) level;
 *                          {@code null} when no index has a volatility
 * @param description       one deterministic sentence summarizing the above
 * @param asOf              newest trading day among the indices; {@code null} without indices
 */
public record MarketContext(
        List<IndexMetrics> indices,
        List<String> unavailable,
        @Nullable Trend overallTrend,
        @Nullable VolatilityLevel overallVolatility,
        String description,
        @Nullable LocalDate asOf) {

    public MarketContext {
        indices = List.copyOf(Objects.requireNonNull(indices, "indices"));
        unavailable = List.copyOf(Objects.requireNonNull(unavailable, "unavailable"));
        Objects.requireNonNull(description, "description");
    }
}
