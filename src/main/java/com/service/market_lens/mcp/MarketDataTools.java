package com.service.market_lens.mcp;

import com.service.market_lens.analysis.FundamentalsAnalysis;
import com.service.market_lens.analysis.FundamentalsService;
import com.service.market_lens.analysis.MarketContextService;
import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.analysis.scoring.RuleResult;
import com.service.market_lens.analysis.scoring.Score;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.marketdata.Tickers;
import com.service.market_lens.metrics.ComputedMetrics;
import com.service.market_lens.metrics.EarningsComparison;
import com.service.market_lens.metrics.IndexMetrics;
import com.service.market_lens.metrics.MarketContext;
import com.service.market_lens.metrics.Trend;
import com.service.market_lens.metrics.VolatilityLevel;
import io.github.resilience4j.ratelimiter.RateLimiter;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;

/**
 * The MCP tools: thin wrappers over the deterministic services, so a tool returns exactly what the REST endpoints
 * compute (same provider caches, throttle, retry and circuit breaker). No LLM is involved in any of them.
 * <p>
 * The descriptions below are the calling model's only documentation: they say what comes back, in which units, and
 * what a call costs. Every call is checked before it reaches the provider: the ticker format first (an invalid one
 * costs nothing), then the {@code mcp-tools} rate limiter, because an MCP client is usually an agent that can fan out
 * over many tickers while the provider's free tier allows 25 requests a day. Failures come back as tool errors with a
 * safe message ({@link McpToolException}); details stay in the log.
 */
class MarketDataTools {

    static final String DISCLAIMER =
            "For information only. Computed from third-party data that may be incomplete or delayed. Not financial advice.";

    private static final Logger log = LoggerFactory.getLogger(MarketDataTools.class);

    private static final String TICKER = "Stock ticker symbol: 1-12 letters, digits, dots or dashes, e.g. AAPL, BRK.B, "
            + "0700.HK. Case-insensitive.";

    private final FundamentalsService fundamentalsService;
    private final MarketContextService marketContextService;
    private final RateLimiter rateLimiter;

    MarketDataTools(FundamentalsService fundamentalsService, MarketContextService marketContextService,
                    RateLimiter rateLimiter) {
        this.fundamentalsService = fundamentalsService;
        this.marketContextService = marketContextService;
        this.rateLimiter = rateLimiter;
    }

    @Tool(name = "get_company_fundamentals", description = """
            Computed fundamental metrics and a rule-based score for one listed company, from its latest quarterly \
            statements and quote. Metrics: price, market cap, revenue, net income and EPS (latest quarter and trailing \
            twelve months), net margin, EBITDA, P/E (GAAP), P/S, P/B, enterprise value, EV/EBITDA, total debt, net \
            debt, debt-to-equity, free cash flow with its margin and yield, revenue growth quarter-over-quarter and \
            year-over-year, and EPS surprise. The score is 0-100 with a base recommendation (BUY, HOLD, SELL, or \
            INSUFFICIENT_DATA when too little data was available), a confidence (LOW, MEDIUM, HIGH) and the outcome \
            of every scoring rule with its rationale. Units: ratios, margins, growth rates, yields and surprises are \
            decimal fractions (0.04 means 4%); money is in the company's reporting currency. A metric is null when the \
            data it needs is missing. Computed in code from third-party data, no AI involved; not financial advice. \
            The first call for a ticker can take a minute or more (several data-provider requests); repeat calls \
            within 24 hours are fast.""")
    CompanyFundamentals getCompanyFundamentals(@ToolParam(description = TICKER) @Nullable String ticker) {
        String symbol = validTicker(ticker);
        return CompanyFundamentals.from(call("get_company_fundamentals", () -> fundamentalsService.analyze(symbol)));
    }

    @Tool(name = "get_recent_earnings", description = """
            Comparison of a company's two most recent quarterly earnings releases: each release (fiscal period, \
            report date, reported and estimated EPS, revenue, net income), quarter-over-quarter growth of revenue, EPS \
            and net income, the EPS and revenue surprise versus analyst estimates with an outcome (BEAT, MISS, \
            INLINE or UNKNOWN), and notable changes. Units: growth rates and surprises are decimal fractions \
            (0.04 means 4%); money is in the company's reporting currency; null when the data is missing. \
            "available": false means the earnings could not be fetched this time (try again later), unlike a company \
            that has simply not reported yet. Computed in code, no AI involved; not financial advice. Uses the same \
            data as get_company_fundamentals, so calling both for one ticker costs no extra provider requests.""")
    RecentEarnings getRecentEarnings(@ToolParam(description = TICKER) @Nullable String ticker) {
        String symbol = validTicker(ticker);
        return RecentEarnings.from(call("get_recent_earnings", () -> fundamentalsService.analyze(symbol)));
    }

    @Tool(name = "get_market_overview", description = """
            Current state of the broad US stock market, from ETFs that track the major indices (e.g. SPY for the \
            S&P 500). Per index: latest price and daily change, 50- and 200-day moving averages, the distance of the \
            price from each, annualized volatility of the recent daily returns, a trend label (UPTREND, DOWNTREND, \
            SIDEWAYS) and a volatility label (LOW, MODERATE, HIGH). Also an overall trend and volatility across the indices and a \
            one-sentence description. Units: change, distances and volatility are decimal fractions (0.04 means 4%). \
            "unavailable" lists indices that could not be fetched this time. Computed in code, no AI involved; not \
            financial advice. Takes no arguments; cached for 15 minutes.""")
    MarketOverview getMarketOverview() {
        return MarketOverview.from(call("get_market_overview", marketContextService::overview));
    }

    private static String validTicker(@Nullable String ticker) {
        if (!Tickers.isValid(ticker)) {
            throw new McpToolException("Invalid ticker. Use 1-12 letters, digits, dots or dashes, starting with a "
                    + "letter or digit, e.g. AAPL, BRK.B or 0700.HK.");
        }
        return Tickers.normalize(ticker);
    }

    /** Rate limit, run, and turn failures into messages the client can act on. */
    private <T> T call(String tool, Supplier<T> work) {
        if (!rateLimiter.acquirePermission()) {
            throw new McpToolException("Too many tool calls. Try again in " + seconds(
                    rateLimiter.getRateLimiterConfig().getLimitRefreshPeriod()) + " seconds.");
        }
        try {
            return work.get();
        } catch (TickerNotFoundException e) {
            throw new McpToolException("No market data found for ticker '" + e.ticker() + "'. Check the symbol.");
        } catch (ProviderRateLimitedException e) {
            log.warn("MCP tool {}: {}", tool, e.getMessage());
            throw new McpToolException("The market data provider's request limit has been reached. Try again "
                    + e.retryAfter().map(wait -> "in " + seconds(wait) + " seconds.").orElse("later."));
        } catch (ProviderUnavailableException e) {
            log.warn("MCP tool {}: {}", tool, e.getMessage(), e.getCause());
            throw new McpToolException("The market data provider is not responding. Try again later.");
        } catch (RuntimeException e) {
            log.error("MCP tool {} failed", tool, e);
            throw new McpToolException("An unexpected error occurred.");
        }
    }

    /** Whole seconds, rounded up so a client that waits that long is not too early. At least 1. */
    private static long seconds(Duration wait) {
        return Math.max(1, (Math.max(0, wait.toMillis()) + 999) / 1000);
    }

    // ----- Tool results (serialized to JSON for the client) -----

    /**
     * @param earningsUnavailable {@code true} when the earnings could not be fetched, so the EPS-surprise rule was
     *                            skipped and the confidence may be lower
     * @param dataAsOf            when the market data was fetched from the provider
     */
    record CompanyFundamentals(String ticker, ComputedMetrics metrics, ScoreSummary score, List<RuleResult> rules,
                               boolean earningsUnavailable, Instant dataAsOf, String disclaimer) {

        static CompanyFundamentals from(FundamentalsAnalysis analysis) {
            Score score = analysis.score();
            return new CompanyFundamentals(analysis.ticker(), analysis.metrics(),
                    new ScoreSummary(score.value(), score.recommendation(), score.confidence(), score.coverage()),
                    score.rules(), analysis.earningsUnavailable(), analysis.dataAsOf(), DISCLAIMER);
        }
    }

    /** The score without its rule list (which is returned as {@code rules}). */
    record ScoreSummary(@Nullable Integer value, Recommendation recommendation, Confidence confidence,
                        BigDecimal coverage) {
    }

    /** @param available {@code false} when the earnings could not be fetched this time; the comparison is then empty */
    record RecentEarnings(String ticker, boolean available, EarningsComparison comparison, Instant dataAsOf,
                          String disclaimer) {

        static RecentEarnings from(FundamentalsAnalysis analysis) {
            return new RecentEarnings(analysis.ticker(), !analysis.earningsUnavailable(), analysis.earnings(),
                    analysis.dataAsOf(), DISCLAIMER);
        }
    }

    /** @param asOf newest trading day in the data */
    record MarketOverview(List<IndexMetrics> indices, List<String> unavailable, @Nullable Trend overallTrend,
                          @Nullable VolatilityLevel overallVolatility, String description, @Nullable LocalDate asOf,
                          String disclaimer) {

        static MarketOverview from(MarketContext context) {
            return new MarketOverview(context.indices(), context.unavailable(), context.overallTrend(),
                    context.overallVolatility(), context.description(), context.asOf(), DISCLAIMER);
        }
    }
}
