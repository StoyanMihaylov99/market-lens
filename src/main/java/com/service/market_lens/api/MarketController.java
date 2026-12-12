package com.service.market_lens.api;

import com.service.market_lens.analysis.MarketContextService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Broad-market endpoints. Lives in {@code api/} while the API is small (CONTEXT.md, package rule 1). */
@RestController
@RequestMapping("/api/v1/market")
class MarketController {

    private final MarketContextService marketContextService;

    MarketController(MarketContextService marketContextService) {
        this.marketContextService = marketContextService;
    }

    /**
     * Trend and volatility of the configured indices. Costs 2 provider calls per index not in the cache (each index is
     * cached on its own, TTL {@code marketlens.cache.ttl.indices}).
     * Partial when some index is unavailable; errors are mapped by {@link ApiExceptionHandler}.
     */
    @GetMapping("/overview")
    MarketOverviewResponse overview() {
        return MarketOverviewResponse.from(marketContextService.overview());
    }
}
