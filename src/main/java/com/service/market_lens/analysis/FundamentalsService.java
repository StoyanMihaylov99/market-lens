package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.ScoringEngine;
import com.service.market_lens.marketdata.CompanyFundamentals;
import com.service.market_lens.marketdata.EarningsReport;
import com.service.market_lens.marketdata.MarketDataException;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.metrics.ComputedMetrics;
import com.service.market_lens.metrics.EarningsComparator;
import com.service.market_lens.metrics.EarningsThresholds;
import com.service.market_lens.metrics.MetricsEngine;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * Fetches fundamentals and recent earnings, computes metrics and the earnings comparison, and scores them. Also the deterministic half of the later
 * {@code AnalysisService} (Phase 5), which adds the LLM narrative on top.
 * <p>
 * Fundamentals failures propagate unchanged; the API layer maps them to HTTP responses. Earnings are optional: if
 * fetching them fails (rate limit, outage), the analysis continues without them — the EPS-surprise rule is skipped and
 * confidence drops — instead of discarding fundamentals that were already paid for.
 */
@Service
public class FundamentalsService {

    /**
     * Releases to fetch: two for the QoQ comparison, plus the same quarters a year earlier for the YoY growth
     * acceleration check (six), with room for a skipped quarter. Costs the same provider calls as fetching two.
     */
    static final int EARNINGS_HISTORY = 8;

    private static final Logger log = LoggerFactory.getLogger(FundamentalsService.class);

    private final MarketDataProvider provider;
    private final ScoringEngine scoringEngine;
    private final EarningsThresholds earningsThresholds;

    FundamentalsService(MarketDataProvider provider, ScoringEngine scoringEngine, EarningsThresholds earningsThresholds) {
        this.provider = provider;
        this.scoringEngine = scoringEngine;
        this.earningsThresholds = earningsThresholds;
    }

    /**
     * @param ticker already validated and upper-cased by the caller (see the {@link MarketDataProvider} contract)
     * @throws com.service.market_lens.marketdata.MarketDataException if the provider fails or does not know the ticker
     */
    public FundamentalsAnalysis analyze(String ticker) {
        CompanyFundamentals fundamentals = provider.getFundamentals(ticker);   // unknown ticker fails here, cheaply
        List<EarningsReport> fetched = recentEarnings(ticker);
        List<EarningsReport> earnings = EarningsComparator.alignTo(fetched == null ? List.of() : fetched,
                latestStatementEnd(fundamentals));
        ComputedMetrics metrics = MetricsEngine.compute(fundamentals, earnings);
        return new FundamentalsAnalysis(ticker, metrics, EarningsComparator.compare(earnings, earningsThresholds),
                scoringEngine.score(metrics), fundamentals.fetchedAt(), fetched == null);
    }

    /** @return the reports, or {@code null} when they could not be fetched (not the same as "none reported yet") */
    private @Nullable List<EarningsReport> recentEarnings(String ticker) {
        try {
            return provider.getRecentEarnings(ticker, EARNINGS_HISTORY);
        } catch (TickerNotFoundException e) {
            throw e; // contradicts the fundamentals that were just found: not a transient gap, so don't hide it
        } catch (MarketDataException e) {
            log.warn("Earnings for {} unavailable, continuing without them: {}", ticker, e.getMessage());
            return null;
        }
    }

    private static @Nullable LocalDate latestStatementEnd(CompanyFundamentals fundamentals) {
        return fundamentals.incomeStatements().isEmpty() ? null : fundamentals.incomeStatements().getFirst().periodEnd();
    }
}
