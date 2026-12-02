package com.service.market_lens.metrics;

import com.service.market_lens.marketdata.EarningsReport;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * The two most recent earnings releases compared, computed by {@link EarningsComparator}. All growth rates and
 * surprises are decimal fractions with 4 decimal places ({@code 0.0462} = 4.62%).
 * <p>
 * Quarter-over-quarter (QoQ) figures are shown as reported; they include seasonality (a holiday quarter followed by a
 * weaker one). Scoring therefore uses year-over-year revenue growth from {@link ComputedMetrics} instead, and the
 * growth acceleration check compares year-over-year rates.
 *
 * @param latest             newest reported release; {@code null} if the company has not reported yet
 * @param previous           the release before it; {@code null} if there is none
 * @param revenueGrowthQoQ   latest vs previous revenue; {@code null} unless both exist, the two releases are consecutive
 *                           quarters and previous revenue is positive
 * @param epsGrowthQoQ       latest vs previous EPS (vendor-reported, adjusted); same conditions, previous EPS positive
 * @param netIncomeGrowthQoQ latest vs previous GAAP net income; same conditions, previous net income positive
 * @param epsSurprise        latest EPS vs its estimate: (actual − estimate) ÷ |estimate|
 * @param revenueSurprise    latest revenue vs its estimate; {@code null} when the provider has no revenue estimates
 * @param epsOutcome         beat / inline / miss from {@code epsSurprise}
 * @param revenueOutcome     beat / inline / miss from {@code revenueSurprise}
 * @param notableChanges     notable changes between the two quarters, in a fixed order (margin, net income, growth)
 */
public record EarningsComparison(
        @Nullable EarningsReport latest,
        @Nullable EarningsReport previous,
        @Nullable BigDecimal revenueGrowthQoQ,
        @Nullable BigDecimal epsGrowthQoQ,
        @Nullable BigDecimal netIncomeGrowthQoQ,
        @Nullable BigDecimal epsSurprise,
        @Nullable BigDecimal revenueSurprise,
        SurpriseOutcome epsOutcome,
        SurpriseOutcome revenueOutcome,
        List<NotableChange> notableChanges) {

    public EarningsComparison {
        Objects.requireNonNull(epsOutcome, "epsOutcome");
        Objects.requireNonNull(revenueOutcome, "revenueOutcome");
        notableChanges = List.copyOf(notableChanges);
    }
}
