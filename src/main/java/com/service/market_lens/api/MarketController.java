package com.service.market_lens.api;

import com.service.market_lens.analysis.MarketContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.service.market_lens.api.ApiDocs.*;

/** Broad-market endpoints. Lives in {@code api/} while the API is small (CONTEXT.md, package rule 1). */
@RestController
@RequestMapping("/api/v1/market")
@Tag(name = "Market", description = "Broad-market context, no language model")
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
    @Operation(summary = "Market trend and volatility",
            description = """
                    Per configured index (ETF proxies `SPY`, `QQQ`, `DIA` on the Alpha Vantage free tier): `trend` \
                    from the price against its 50- and 200-day averages (more than 1% above both = `UPTREND`, more \
                    than 1% below both = `DOWNTREND`, else `SIDEWAYS`) and `volatilityLevel` from the annualized \
                    volatility of the last 20 daily returns (below 15% `LOW`, 25% and above `HIGH`). \
                    `overallTrend` is the majority vote (`SIDEWAYS` when mixed), `overallVolatility` the median.

                    An index that can't be fetched is listed in `unavailable` and the rest are used; only when none \
                    is available does the call fail. Each index is cached for 15 min; a miss costs 2 requests.""")
    @ApiResponse(responseCode = "200", description = "Market overview, possibly partial (see `unavailable`)",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = MarketOverviewResponse.class),
                    examples = @ExampleObject(name = "SPY", ref = EXAMPLE_MARKET_OVERVIEW)))
    @ApiResponse(responseCode = "503", description = "No index could be fetched",
            headers = @Header(name = RETRY_AFTER, description = RETRY_AFTER_DESCRIPTION + " (when known)",
                    schema = @Schema(type = "integer")),
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = {
                            @ExampleObject(name = "unavailable", ref = EXAMPLE_MARKET_DATA_UNAVAILABLE),
                            @ExampleObject(name = "rate limited", ref = EXAMPLE_MARKET_DATA_RATE_LIMITED)}))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    MarketOverviewResponse overview() {
        return MarketOverviewResponse.from(marketContextService.overview());
    }
}
