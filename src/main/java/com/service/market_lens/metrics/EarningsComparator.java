package com.service.market_lens.metrics;

import com.service.market_lens.marketdata.EarningsReport;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.service.market_lens.metrics.MetricsMath.divideByPositive;
import static com.service.market_lens.metrics.MetricsMath.growth;
import static com.service.market_lens.metrics.MetricsMath.subtract;
import static com.service.market_lens.metrics.MetricsMath.surprise;

/**
 * Compares the two latest earnings releases. Pure and stateless like {@link MetricsEngine}.
 * <p>
 * Never throws for missing data: fewer than two releases, a gap between them or a missing value gives a partial
 * result with {@code null} fields and {@link SurpriseOutcome#UNKNOWN}. Quarter-over-quarter comparisons are made only
 * when the two releases are consecutive quarters; year-over-year ones only against the same quarter a year earlier.
 */
public final class EarningsComparator {

    private EarningsComparator() {
    }

    /**
     * @param reports    reported releases, newest first (as the market data port returns them). Two are enough for
     *                   the QoQ figures; the growth acceleration check needs the same quarters a year earlier too,
     *                   so pass six or more
     * @param thresholds what counts as inline and as notable
     */
    public static EarningsComparison compare(List<EarningsReport> reports, EarningsThresholds thresholds) {
        EarningsReport latest = reports.isEmpty() ? null : reports.getFirst();
        EarningsReport previous = reports.size() < 2 ? null : reports.get(1);
        boolean consecutive = latest != null && previous != null
                && Periods.consecutiveQuarters(latest.periodEnd(), previous.periodEnd());

        BigDecimal epsSurprise = latest == null ? null : surprise(latest.epsActual(), latest.epsEstimate());
        BigDecimal revenueSurprise = latest == null ? null : surprise(latest.revenueActual(), latest.revenueEstimate());

        return new EarningsComparison(
                latest,
                previous,
                consecutive ? growth(latest.revenueActual(), previous.revenueActual()) : null,
                consecutive ? growth(latest.epsActual(), previous.epsActual()) : null,
                consecutive ? growth(latest.netIncome(), previous.netIncome()) : null,
                epsSurprise,
                revenueSurprise,
                outcome(epsSurprise, thresholds.surpriseBand()),
                outcome(revenueSurprise, thresholds.surpriseBand()),
                consecutive ? notableChanges(latest, previous, reports, thresholds) : List.of());
    }

    /**
     * The releases whose quarter the statements already cover: period end on or before {@code latestStatementEnd}.
     * Alpha Vantage lists a new release in {@code EARNINGS} days before {@code INCOME_STATEMENT} has that quarter; without
     * this, one response would score EPS surprise for the new quarter and growth/TTM for the previous one. Releases
     * without a period end cannot be placed and are dropped. If there are no statements ({@code null}), all are kept.
     *
     * @param reports newest first; the result keeps the order
     */
    public static List<EarningsReport> alignTo(List<EarningsReport> reports, @Nullable LocalDate latestStatementEnd) {
        if (latestStatementEnd == null) {
            return List.copyOf(reports);
        }
        return reports.stream()
                .filter(r -> r.periodEnd() != null && !r.periodEnd().isAfter(latestStatementEnd))
                .toList();
    }

    static SurpriseOutcome outcome(@Nullable BigDecimal surprise, BigDecimal band) {
        if (surprise == null) {
            return SurpriseOutcome.UNKNOWN;
        }
        if (surprise.compareTo(band) > 0) {
            return SurpriseOutcome.BEAT;
        }
        return surprise.compareTo(band.negate()) < 0 ? SurpriseOutcome.MISS : SurpriseOutcome.INLINE;
    }

    private static List<NotableChange> notableChanges(EarningsReport latest, EarningsReport previous,
                                                      List<EarningsReport> reports, EarningsThresholds thresholds) {
        List<NotableChange> changes = new ArrayList<>();

        BigDecimal latestMargin = divideByPositive(latest.netIncome(), latest.revenueActual());
        BigDecimal previousMargin = divideByPositive(previous.netIncome(), previous.revenueActual());
        BigDecimal marginChange = subtract(latestMargin, previousMargin);
        if (marginChange != null && marginChange.abs().compareTo(thresholds.marginSwing()) >= 0) {
            changes.add(new NotableChange(marginChange.signum() > 0
                    ? NotableChange.Type.NET_MARGIN_UP : NotableChange.Type.NET_MARGIN_DOWN, previousMargin, latestMargin));
        }

        BigDecimal latestIncome = latest.netIncome();
        BigDecimal previousIncome = previous.netIncome();
        if (latestIncome != null && previousIncome != null) {
            if (previousIncome.signum() <= 0 && latestIncome.signum() > 0) {
                changes.add(new NotableChange(NotableChange.Type.NET_INCOME_TURNED_POSITIVE, previousIncome, latestIncome));
            } else if (previousIncome.signum() > 0 && latestIncome.signum() <= 0) {
                changes.add(new NotableChange(NotableChange.Type.NET_INCOME_TURNED_NEGATIVE, previousIncome, latestIncome));
            }
        }

        BigDecimal latestGrowth = yearOverYearRevenueGrowth(latest, reports);
        BigDecimal previousGrowth = yearOverYearRevenueGrowth(previous, reports);
        BigDecimal growthChange = subtract(latestGrowth, previousGrowth);
        if (growthChange != null && growthChange.abs().compareTo(thresholds.growthChange()) >= 0) {
            changes.add(new NotableChange(growthChange.signum() > 0
                    ? NotableChange.Type.REVENUE_GROWTH_ACCELERATED : NotableChange.Type.REVENUE_GROWTH_DECELERATED,
                    previousGrowth, latestGrowth));
        }
        return changes;
    }

    /** Revenue growth versus the release for the same quarter one year earlier, if that release is in the list. */
    private static @Nullable BigDecimal yearOverYearRevenueGrowth(EarningsReport report, List<EarningsReport> reports) {
        return reports.stream()
                .filter(r -> Periods.oneYearApart(report.periodEnd(), r.periodEnd()))
                .findFirst()
                .map(yearAgo -> growth(report.revenueActual(), yearAgo.revenueActual()))
                .orElse(null);
    }
}
