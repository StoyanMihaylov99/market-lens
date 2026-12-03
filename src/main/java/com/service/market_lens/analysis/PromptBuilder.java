package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.analysis.scoring.RuleResult;
import com.service.market_lens.analysis.scoring.Score;
import com.service.market_lens.marketdata.EarningsReport;
import com.service.market_lens.metrics.ComputedMetrics;
import com.service.market_lens.metrics.EarningsComparison;
import com.service.market_lens.metrics.IndexMetrics;
import com.service.market_lens.metrics.MarketContext;
import com.service.market_lens.metrics.NotableChange;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Renders the computed data into the user prompt. Deterministic: the same input gives the same text (snapshot-tested).
 * <p>
 * Everything the model may cite is <b>pre-formatted</b> here (percentages, multiples, money in millions/billions),
 * so the model never converts or computes a number. Missing values are written as {@code n/a}.
 */
final class PromptBuilder {

    private static final String NA = "n/a";

    private PromptBuilder() {
    }

    static String userPrompt(FundamentalsAnalysis fundamentals, @Nullable MarketContext market) {
        ComputedMetrics m = fundamentals.metrics();
        Score score = fundamentals.score();
        String currency = m.reportingCurrency() == null ? "" : " " + m.reportingCurrency();
        StringBuilder p = new StringBuilder();

        p.append("Company: ").append(fundamentals.ticker()).append('\n')
                .append("Latest quarter ends: ").append(text(m.latestPeriodEnd())).append('\n')
                .append("Data fetched: ").append(fundamentals.dataAsOf()).append("\n\n");

        p.append("## Rule-based score (computed by code)\n")
                .append("Score: ").append(score.value() == null ? NA : score.value() + "/100")
                .append(", recommendation ").append(score.recommendation())
                .append(", confidence ").append(score.confidence())
                .append(" (").append(applied(score)).append(" of ").append(score.rules().size())
                .append(" rules had data)\n");
        for (RuleResult r : score.rules()) {
            p.append("- ").append(r.rule()).append(": ")
                    .append(r.applied() ? r.points() + "/" + r.maxPoints() + " points" : "skipped")
                    .append(". ").append(r.rationale()).append('\n');
        }

        p.append("\n## Metrics (trailing twelve months unless noted)\n")
                .append("- Price: ").append(number(m.price())).append('\n')
                .append("- Market cap: ").append(money(m.marketCap(), currency)).append('\n')
                .append("- Revenue: ").append(money(m.revenueTtm(), currency))
                .append("; latest quarter ").append(money(m.revenueLatestQuarter(), currency)).append('\n')
                .append("- Net income: ").append(money(m.netIncomeTtm(), currency))
                .append("; latest quarter ").append(money(m.netIncomeLatestQuarter(), currency)).append('\n')
                .append("- EPS (GAAP): ").append(number(m.epsTtm())).append('\n')
                .append("- Net margin: ").append(percent(m.netMargin())).append('\n')
                .append("- P/E: ").append(number(m.priceToEarnings()))
                .append("; P/S: ").append(number(m.priceToSales()))
                .append("; P/B: ").append(number(m.priceToBook()))
                .append("; EV/EBITDA: ").append(number(m.evToEbitda())).append('\n')
                .append("- Debt-to-equity: ").append(number(m.debtToEquity()))
                .append("; total debt ").append(money(m.totalDebt(), currency))
                .append("; net debt ").append(money(m.netDebt(), currency)).append(" (negative = net cash)\n")
                .append("- Free cash flow: ").append(money(m.freeCashFlowTtm(), currency))
                .append("; margin ").append(percent(m.freeCashFlowMargin()))
                .append("; yield ").append(percent(m.freeCashFlowYield())).append('\n')
                .append("- Revenue growth: year over year ").append(signedPercent(m.revenueGrowthYoY()))
                .append("; quarter over quarter ").append(signedPercent(m.revenueGrowthQoQ()))
                .append(" (includes seasonality)\n");

        appendEarnings(p, fundamentals.earnings(), currency);
        appendMarket(p, market);

        p.append("\n## Task\n");
        if (score.recommendation() == Recommendation.INSUFFICIENT_DATA) {
            p.append("The rule-based recommendation is INSUFFICIENT_DATA. Keep it, leave deviationReason empty, and say ")
                    .append("in the summary which data is missing.\n");
        } else {
            p.append("The rule-based recommendation is ").append(score.recommendation())
                    .append(". Keep it, or move one step (").append(neighbours(score.recommendation()))
                    .append(") only with a concrete reason from the data above in deviationReason. ")
                    .append("If you keep it, leave deviationReason empty.\n");
        }
        return p.toString();
    }

    private static void appendEarnings(StringBuilder p, EarningsComparison e, String currency) {
        p.append("\n## Latest two earnings releases\n");
        if (e.latest() == null) {
            p.append("No earnings data.\n");
            return;
        }
        p.append("- Latest: ").append(release(e.latest())).append('\n');
        p.append("- Previous: ").append(e.previous() == null ? NA : release(e.previous())).append('\n');
        p.append("- EPS surprise: ").append(signedPercent(e.epsSurprise()));
        if (e.epsSurprise() != null) {
            p.append(" (").append(e.epsOutcome()).append(')');
        }
        p.append("; revenue surprise: ").append(signedPercent(e.revenueSurprise())).append('\n');
        p.append("- Quarter over quarter: revenue ").append(signedPercent(e.revenueGrowthQoQ()))
                .append(", EPS ").append(signedPercent(e.epsGrowthQoQ()))
                .append(", net income ").append(signedPercent(e.netIncomeGrowthQoQ())).append('\n');
        for (NotableChange c : e.notableChanges()) {
            p.append("- Notable: ").append(c.type()).append(" from ").append(changeValue(c, c.previous(), currency))
                    .append(" to ").append(changeValue(c, c.latest(), currency)).append('\n');
        }
    }

    /** Margin and growth changes carry fractions; net income sign flips carry money (see {@link NotableChange}). */
    private static String changeValue(NotableChange change, BigDecimal value, String currency) {
        return switch (change.type()) {
            case NET_INCOME_TURNED_POSITIVE, NET_INCOME_TURNED_NEGATIVE -> money(value, currency);
            case NET_MARGIN_UP, NET_MARGIN_DOWN, REVENUE_GROWTH_ACCELERATED, REVENUE_GROWTH_DECELERATED -> percent(value);
        };
    }

    private static String release(EarningsReport r) {
        return "quarter ending " + text(r.periodEnd()) + ", reported " + r.reportDate()
                + ", EPS " + number(r.epsActual()) + " vs estimate " + number(r.epsEstimate());
    }

    private static void appendMarket(StringBuilder p, @Nullable MarketContext market) {
        p.append("\n## Market context\n");
        if (market == null) {
            p.append("Market data unavailable.\n");
            return;
        }
        p.append(market.description()).append('\n');
        for (IndexMetrics i : market.indices()) {
            p.append("- ").append(i.name() == null ? i.symbol() : i.name()).append(": ")
                    .append(i.trend() == null ? "trend " + NA : i.trend())
                    .append(", ").append(signedPercent(i.distanceFromTwoHundredDay())).append(" vs 200-day average")
                    .append(", volatility ").append(percent(i.volatility()))
                    .append(i.volatilityLevel() == null ? "" : " (" + i.volatilityLevel() + ")").append('\n');
        }
    }

    private static long applied(Score score) {
        return score.rules().stream().filter(RuleResult::applied).count();
    }

    private static String neighbours(Recommendation base) {
        return switch (base) {
            case BUY -> "to HOLD";
            case HOLD -> "to BUY or SELL";
            case SELL -> "to HOLD";
            case INSUFFICIENT_DATA -> "none";
        };
    }

    // ------------------------------------------------------------------ formatting (BigDecimal: no locale involved)

    static String number(@Nullable BigDecimal value) {
        return value == null ? NA : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    static String percent(@Nullable BigDecimal fraction) {
        return fraction == null ? NA : fraction.movePointRight(2).setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
    }

    static String signedPercent(@Nullable BigDecimal fraction) {
        return fraction == null || fraction.signum() < 0 ? percent(fraction) : "+" + percent(fraction);
    }

    /** Money in millions, billions or trillions with 2 decimals, e.g. {@code 391.04 billion USD}. */
    static String money(@Nullable BigDecimal value, String currency) {
        if (value == null) {
            return NA;
        }
        BigDecimal abs = value.abs();
        String[] units = {" trillion", " billion", " million"};
        int[] exponents = {12, 9, 6};
        for (int i = 0; i < units.length; i++) {
            if (abs.compareTo(BigDecimal.ONE.movePointRight(exponents[i])) >= 0) {
                return value.movePointLeft(exponents[i]).setScale(2, RoundingMode.HALF_UP).toPlainString()
                        + units[i] + currency;
            }
        }
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString() + currency;
    }

    private static String text(@Nullable Object value) {
        return value == null ? NA : value.toString();
    }
}
