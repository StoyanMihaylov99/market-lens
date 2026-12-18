package com.service.market_lens.api;

import com.service.market_lens.metrics.IndexMetrics;
import com.service.market_lens.metrics.MarketContext;
import com.service.market_lens.metrics.Trend;
import com.service.market_lens.metrics.VolatilityLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

import java.time.LocalDate;
import java.util.List;

/**
 * Body of {@code GET /api/v1/market/overview}: deterministic labels for the broad market, no LLM.
 * Field descriptions are the {@link Schema} annotations.
 */
public record MarketOverviewResponse(
        @Schema(description = "Per index: price, 50/200-day averages, distances from them and annualized volatility "
                + "(decimal fractions), trend and volatility labels") List<IndexMetrics> indices,
        @Schema(description = "Configured index symbols that could not be fetched this time") List<String> unavailable,
        @Schema(description = "Majority vote of the indices' trends; `SIDEWAYS` when mixed") @Nullable Trend overallTrend,
        @Schema(description = "Median of the indices' volatility levels") @Nullable VolatilityLevel overallVolatility,
        @Schema(description = "One sentence summing up the labels") String description,
        @Schema(description = "Newest trading day in the data") @Nullable LocalDate asOf,
        String disclaimer) {

    static MarketOverviewResponse from(MarketContext context) {
        return new MarketOverviewResponse(context.indices(), context.unavailable(), context.overallTrend(),
                context.overallVolatility(), context.description(), context.asOf(), FundamentalsResponse.DISCLAIMER);
    }
}
