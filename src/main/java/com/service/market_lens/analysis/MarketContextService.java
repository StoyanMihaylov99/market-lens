package com.service.market_lens.analysis;

import com.service.market_lens.marketdata.MarketDataException;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.metrics.IndexMetrics;
import com.service.market_lens.metrics.MarketContext;
import com.service.market_lens.metrics.MarketContextEngine;
import com.service.market_lens.metrics.MarketThresholds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Fetches the configured indices and builds the {@link MarketContext}. Deterministic, no LLM.
 * <p>
 * One missing index must not cost the whole overview, so indices are fetched <b>one at a time</b> and a failed one is
 * listed as unavailable (partial context). Only when <b>none</b> is available does the request fail:
 * <ul>
 *   <li>rate limit → {@link ProviderRateLimitedException} (HTTP 503 with {@code Retry-After});</li>
 *   <li>outage → {@link ProviderUnavailableException} (HTTP 503);</li>
 *   <li>no data for any index ({@link TickerNotFoundException} everywhere) → {@link ProviderUnavailableException}
 *       (HTTP 503), not a 404 for a ticker the client never sent. The adapter raises "not found" both for an unknown
 *       symbol and for an empty answer, so it cannot be told apart from a temporary gap here; a wrong symbol shows up
 *       as a WARN on every request.</li>
 * </ul>
 * After a rate limit the remaining indices are not requested: the quota is gone, they would only fail more slowly.
 */
@Service
public class MarketContextService {

    private static final Logger log = LoggerFactory.getLogger(MarketContextService.class);

    private final MarketDataProvider provider;
    private final List<MarketContextProperties.Index> indices;
    private final MarketThresholds thresholds;

    MarketContextService(MarketDataProvider provider, MarketContextProperties properties, MarketThresholds thresholds) {
        this.provider = provider;
        this.indices = properties.indices();
        this.thresholds = thresholds;
    }

    /**
     * @throws MarketDataException if no configured index could be fetched
     */
    public MarketContext overview() {
        List<IndexMetrics> available = new ArrayList<>();
        List<String> unavailable = new ArrayList<>();
        MarketDataException firstProviderFailure = null;
        boolean rateLimited = false;

        for (MarketContextProperties.Index index : indices) {
            if (rateLimited) {
                unavailable.add(index.symbol());
                continue;
            }
            try {
                var snapshot = provider.getIndices(List.of(index.symbol())).getFirst();
                available.add(MarketContextEngine.analyze(snapshot, index.name(), thresholds));
            } catch (TickerNotFoundException e) {
                log.warn("No data for index {} (unknown symbol or empty provider answer; if it persists, check "
                        + "marketlens.market-context.indices)", index.symbol());
                unavailable.add(index.symbol());
            } catch (MarketDataException e) {
                log.warn("Index {} unavailable, continuing without it: {}", index.symbol(), e.getMessage());
                unavailable.add(index.symbol());
                rateLimited = e instanceof ProviderRateLimitedException;
                if (firstProviderFailure == null || rateLimited) {
                    firstProviderFailure = e;
                }
            }
        }

        if (available.isEmpty()) {
            if (firstProviderFailure != null) {
                throw firstProviderFailure;
            }
            throw new ProviderUnavailableException("market-data", "no data for any configured index " + unavailable, null);
        }
        return MarketContextEngine.summarize(available, unavailable);
    }
}
