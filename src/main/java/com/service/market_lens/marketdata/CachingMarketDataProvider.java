package com.service.market_lens.marketdata;

import org.springframework.cache.annotation.Cacheable;

import java.util.List;
import java.util.Objects;

/**
 * Cache-first {@link MarketDataProvider} (CONTEXT.md principle 4): answers from Redis when it can and calls the vendor
 * adapter only on a miss. It is the {@code MarketDataProvider} every feature gets injected; the adapter itself is
 * {@link VendorAdapter}-qualified.
 * <p>
 * What is cached is the vendor-neutral domain data, not computed results: metrics and scores are recomputed on every
 * request (cheap, and a scoring change takes effect at once), the provider is called at most once per TTL. Keys are
 * the tickers as given; callers pass them validated and upper-cased (the port's contract), so {@code aapl} and
 * {@code AAPL} cannot become two entries.
 * <p>
 * Only successful answers are stored: exceptions (unknown ticker, outage, rate limit) are never cached. Fundamentals
 * and earnings change quarterly, the quote inside the fundamentals daily (free tier: end-of-day), indices are kept
 * shorter. TTLs: {@code marketlens.cache.ttl.*}.
 * <p>
 * Not final: Spring applies {@code @Cacheable} through a subclass proxy.
 */
class CachingMarketDataProvider implements MarketDataProvider {

    static final String FUNDAMENTALS = "fundamentals";
    static final String EARNINGS = "earnings";
    static final String INDICES = "indices";

    private final MarketDataProvider vendor;

    CachingMarketDataProvider(MarketDataProvider vendor) {
        this.vendor = Objects.requireNonNull(vendor);
    }

    /** Key {@code fundamentals::AAPL}. */
    @Override
    @Cacheable(cacheNames = FUNDAMENTALS, key = "#ticker")
    public CompanyFundamentals getFundamentals(String ticker) {
        return vendor.getFundamentals(ticker);
    }

    /** Key {@code earnings::AAPL:8}: a different count is a different answer. */
    @Override
    @Cacheable(cacheNames = EARNINGS, key = "#ticker + ':' + #count")
    public List<EarningsReport> getRecentEarnings(String ticker, int count) {
        return vendor.getRecentEarnings(ticker, count);
    }

    /**
     * Key {@code indices::SPY}, or {@code indices::SPY,QQQ} for several symbols at once. The market overview asks for one
     * index at a time, so each index is cached on its own and a failed one is simply asked again next time.
     */
    @Override
    @Cacheable(cacheNames = INDICES, key = "T(java.lang.String).join(',', #symbols)")
    public List<IndexSnapshot> getIndices(List<String> symbols) {
        return vendor.getIndices(symbols);
    }
}
