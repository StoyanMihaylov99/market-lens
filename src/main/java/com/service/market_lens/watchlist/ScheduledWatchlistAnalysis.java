package com.service.market_lens.watchlist;

import com.service.market_lens.analysis.AnalysisService;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The scheduled run ({@code marketlens.watchlist.schedule}): a new analysis of every watched ticker, each recorded in
 * the history by {@link AnalysisService#analyzeScheduled}.
 * <ul>
 *   <li>One ticker at a time, on the scheduler thread. The provider's request throttle (12 s between Alpha Vantage
 *       calls) spaces the requests, so the run takes as long as the provider needs; nothing runs in parallel.</li>
 *   <li>A failed ticker (unknown, provider outage, the LLM failing) is logged and skipped; the run goes on.</li>
 *   <li>The provider's rate limit (the daily quota on Alpha Vantage's free tier) stops the run: the remaining tickers
 *       would fail the same way, and each try would cost another rejected request.</li>
 * </ul>
 */
class ScheduledWatchlistAnalysis {

    private static final Logger log = LoggerFactory.getLogger(ScheduledWatchlistAnalysis.class);

    private final WatchlistService watchlists;
    private final AnalysisService analysis;
    private final Clock clock;

    ScheduledWatchlistAnalysis(WatchlistService watchlists, AnalysisService analysis, Clock clock) {
        this.watchlists = watchlists;
        this.analysis = analysis;
        this.clock = clock;
    }

    /** What one run did; {@code skipped} are the tickers not tried after the provider's rate limit. */
    record Result(int analysed, int failed, int skipped) {
    }

    Result run() {
        List<String> tickers = watchlists.watchedTickers();
        if (tickers.isEmpty()) {
            log.info("Scheduled analysis: no watched tickers");
            return new Result(0, 0, 0);
        }
        Instant start = clock.instant();
        log.info("Scheduled analysis of {} tickers: {}", tickers.size(), tickers);
        int analysed = 0;
        int failed = 0;
        int skipped = 0;
        for (int i = 0; i < tickers.size(); i++) {
            String ticker = tickers.get(i);
            try {
                analysis.analyzeScheduled(ticker);
                analysed++;
            } catch (ProviderRateLimitedException e) {
                failed++;
                skipped = tickers.size() - i - 1;
                log.warn("Scheduled analysis stopped at {}: market data rate limit reached, {} tickers not analysed",
                        ticker, skipped);
                break;
            } catch (RuntimeException e) {
                failed++;
                log.warn("Scheduled analysis of {} failed: {}", ticker, e.toString());
            }
        }
        log.info("Scheduled analysis done in {}s: {} analysed, {} failed, {} skipped",
                Duration.between(start, clock.instant()).toSeconds(), analysed, failed, skipped);
        return new Result(analysed, failed, skipped);
    }
}
