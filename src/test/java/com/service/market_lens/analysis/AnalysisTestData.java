package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.analysis.scoring.ScoringTestData;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import com.service.market_lens.metrics.EarningsComparator;
import com.service.market_lens.metrics.MarketContext;
import com.service.market_lens.metrics.MarketContextEngine;
import com.service.market_lens.metrics.MarketThresholds;
import com.service.market_lens.metrics.MetricsEngine;

import java.math.BigDecimal;
import java.util.List;

/** Real-data inputs for analysis tests: AAPL fundamentals + earnings and the SPY index from the recorded fixtures. */
public final class AnalysisTestData {

    public static final MarketThresholds MARKET =
            new MarketThresholds(new BigDecimal("0.01"), 20, new BigDecimal("0.15"), new BigDecimal("0.25"));

    private AnalysisTestData() {
    }

    /** AAPL: score 63, HOLD, HIGH confidence. */
    public static FundamentalsAnalysis apple() {
        var fundamentals = AlphaVantageFixtures.fundamentals("AAPL");
        var earnings = AlphaVantageFixtures.earnings("AAPL", FundamentalsService.EARNINGS_HISTORY);
        var metrics = MetricsEngine.compute(fundamentals, earnings);
        return new FundamentalsAnalysis("AAPL", metrics, EarningsComparator.compare(earnings, ScoringTestData.EARNINGS),
                ScoringTestData.engine().score(metrics), fundamentals.fetchedAt(), false);
    }

    /** SPY only: DOWNTREND, MODERATE; QQQ listed as unavailable. */
    public static MarketContext market() {
        return MarketContextEngine.summarize(
                List.of(MarketContextEngine.analyze(AlphaVantageFixtures.indexSnapshot("SPY"), "S&P 500 (SPY)", MARKET)),
                List.of("QQQ"));
    }

    /** SPY only, nothing unavailable: what a complete (cacheable) analysis has. */
    public static MarketContext completeMarket() {
        return MarketContextEngine.summarize(
                List.of(MarketContextEngine.analyze(AlphaVantageFixtures.indexSnapshot("SPY"), "S&P 500 (SPY)", MARKET)),
                List.of());
    }

    public static AnalysisNarrative narrative(Recommendation recommendation, String deviationReason) {
        return new AnalysisNarrative(recommendation, deviationReason,
                List.of("Net margin 27.60% is high"), List.of("P/E 38.65 is above 35"),
                List.of("Valuation leaves little room for disappointment"),
                "The broad market is in a downtrend with moderate volatility.",
                "Profitable and growing, but expensive.");
    }
}
