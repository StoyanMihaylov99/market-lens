package com.service.market_lens.analysis;

import com.service.market_lens.ai.StructuredOutputClient;
import com.service.market_lens.metrics.MarketContext;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Orchestrates {@code GET /api/v1/analysis/{ticker}}: data → metrics → score (code) → narrative (LLM).
 * <ul>
 *   <li>Fundamentals/earnings (on the calling thread) and the market context (on a virtual thread) are fetched <b>in
 *       parallel</b>. With Alpha
 *       Vantage's shared 12 s throttle this saves little today, but costs nothing and helps faster providers.</li>
 *   <li>Fundamentals are required: their failure propagates (and cancels the market fetch). The market context is
 *       optional: if it fails, the analysis continues and the narrative says the market data is missing.</li>
 *   <li>The narrative must pass Bean Validation, {@link RecommendationGuard} and {@link NumberGuard}; invalid output
 *       is retried with feedback by the {@link StructuredOutputClient}.</li>
 *   <li>Results are cached per ticker (cache {@value #CACHE}, TTL {@code marketlens.cache.ttl.analysis}), but only
 *       {@linkplain Analysis#complete() complete} ones: an analysis made during an outage is not served for an hour.
 *       The provider data underneath has its own, longer-lived caches, so a cache miss here usually costs only the LLM
 *       call.</li>
 *   <li>Every analysis generated here (not the cache hits) is recorded in the {@link AnalysisHistory}.</li>
 * </ul>
 */
@Service
public class AnalysisService {

    /** Cache name; key = the ticker. */
    static final String CACHE = "analysis";
    /** Resilience4j rate limiter for {@link #refresh}. */
    static final String REFRESH_LIMITER = "analysis-refresh";

    private static final Logger log = LoggerFactory.getLogger(AnalysisService.class);

    private final FundamentalsService fundamentalsService;
    private final MarketContextService marketContextService;
    private final StructuredOutputClient llm;
    private final String systemPrompt;
    private final Clock clock;
    private final RateLimiter refreshLimiter;
    private final AnalysisHistory history;

    AnalysisService(FundamentalsService fundamentalsService, MarketContextService marketContextService,
                    StructuredOutputClient llm, @Value("classpath:prompts/analysis-system.st") Resource systemPrompt,
                    Clock clock, RateLimiterRegistry rateLimiters, AnalysisHistory history) {
        this.fundamentalsService = fundamentalsService;
        this.marketContextService = marketContextService;
        this.llm = llm;
        this.systemPrompt = read(systemPrompt);
        this.clock = clock;
        this.refreshLimiter = rateLimiters.rateLimiter(REFRESH_LIMITER);
        this.history = history;
    }

    /**
     * The cached analysis, or a new one on a miss.
     *
     * @param ticker already validated and upper-cased by the caller
     * @throws com.service.market_lens.marketdata.MarketDataException if fundamentals cannot be fetched
     * @throws com.service.market_lens.ai.LlmException                if the LLM fails or keeps returning invalid output
     */
    @Cacheable(cacheNames = CACHE, key = "#ticker", unless = "!#result.complete()")
    public Analysis analyze(String ticker) {
        return generate(ticker, AnalysisTrigger.ON_DEMAND);
    }

    /**
     * A new analysis even when one is cached; it replaces the cached one (if complete). The narrative is written
     * again; the provider data still comes from its own caches, so it is at most their TTL old.
     *
     * @throws RefreshRateLimitedException when refreshes come too often (each one is an LLM call)
     * @see #analyze(String)
     */
    @CachePut(cacheNames = CACHE, key = "#ticker", unless = "!#result.complete()")
    public Analysis refresh(String ticker) {
        if (!refreshLimiter.acquirePermission()) {
            throw new RefreshRateLimitedException(refreshLimiter.getRateLimiterConfig().getLimitRefreshPeriod());
        }
        return generate(ticker, AnalysisTrigger.ON_DEMAND);
    }

    /**
     * A new analysis for the watchlist schedule: like {@link #refresh} (it replaces the cached one), but not
     * rate-limited, because the schedule runs once per watched ticker and the provider throttle already spaces it.
     *
     * @see #analyze(String)
     */
    @CachePut(cacheNames = CACHE, key = "#ticker", unless = "!#result.complete()")
    public Analysis analyzeScheduled(String ticker) {
        return generate(ticker, AnalysisTrigger.SCHEDULED);
    }

    /** Builds a new analysis and records it in the {@link AnalysisHistory}. Failures are not recorded. */
    private Analysis generate(String ticker, AnalysisTrigger trigger) {
        FundamentalsAnalysis fundamentals;
        MarketContext market;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            // executor.submit, not CompletableFuture: only a FutureTask's cancel(true) interrupts the running task,
            // and close() below waits for it. Interrupted, the provider throttle stops waiting at once.
            Future<MarketContext> marketFuture = executor.submit(this::marketContextOrNull);
            try {
                fundamentals = fundamentalsService.analyze(ticker); // on this thread, while the market loads
            } catch (RuntimeException e) {
                marketFuture.cancel(true);
                throw e;
            }
            market = join(marketFuture);
        }

        String userPrompt = PromptBuilder.userPrompt(fundamentals, market);
        AnalysisNarrative narrative = llm.generate(systemPrompt, userPrompt, AnalysisNarrative.class,
                n -> rules(fundamentals, userPrompt, n));
        Analysis analysis = new Analysis(fundamentals, market, narrative, clock.instant());
        history.record(analysis, trigger);
        return analysis;
    }

    /** Checks beyond Bean Validation: the one-step recommendation rule and numbers taken only from the data. */
    private static List<String> rules(FundamentalsAnalysis fundamentals, String userPrompt, AnalysisNarrative n) {
        List<String> problems = new ArrayList<>(RecommendationGuard.check(fundamentals.score().recommendation(), n));
        problems.addAll(NumberGuard.check(n, userPrompt));
        return problems;
    }

    private @Nullable MarketContext marketContextOrNull() {
        try {
            return marketContextService.overview();
        } catch (RuntimeException e) {
            if (!Thread.currentThread().isInterrupted()) { // interrupted = cancelled because fundamentals failed
                log.warn("Market context unavailable, analysing without it: {}", e.getMessage());
            }
            return null;
        }
    }

    /** {@link #marketContextOrNull} never throws, so a failure here can only be an interrupt of this thread. */
    private static @Nullable MarketContext join(Future<MarketContext> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            return null;
        }
    }

    private static String read(Resource resource) {
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read system prompt " + resource, e);
        }
    }
}
