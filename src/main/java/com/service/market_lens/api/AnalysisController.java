package com.service.market_lens.api;

import com.service.market_lens.analysis.AnalysisHistory;
import com.service.market_lens.analysis.AnalysisService;
import com.service.market_lens.marketdata.Tickers;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.service.market_lens.api.ApiDocs.*;

/** Full analysis endpoint. Lives in {@code api/} while the API is small (CONTEXT.md, package rule 1). */
@RestController
@RequestMapping("/api/v1/analysis")
@Tag(name = "Analysis", description = "Computed data interpreted by a language model")
class AnalysisController {

    private final AnalysisService analysisService;
    private final AnalysisHistory history;

    AnalysisController(AnalysisService analysisService, AnalysisHistory history) {
        this.analysisService = analysisService;
        this.history = history;
    }

    /**
     * Metrics, score and market context from code, interpretation from the LLM. Served from the cache when a complete
     * analysis of the ticker is there (TTL {@code CACHE_TTL_MINUTES}); otherwise built, which costs the provider calls
     * not already cached plus one or more LLM calls.
     *
     * @param refresh {@code true} = build a new analysis even if one is cached (a new LLM call on the cached provider
     *                data); rate-limited, 429 when used too often
     */
    @GetMapping("/{ticker}")
    @Operation(summary = "Full analysis with recommendation",
            description = """
                    Everything from `/fundamentals` and `/market/overview`, interpreted by a language model. Every \
                    number, the score, the confidence and the market labels come from code; the model writes the \
                    text fields and may move the rule-based recommendation one step (`BUY` ↔ `HOLD` ↔ `SELL`), \
                    giving a `deviationReason`. `INSUFFICIENT_DATA` is never changed. The text is checked in code \
                    (recommendation moves, numbers not in the data) and the model is asked again, up to 3 attempts.

                    Served from the cache for `CACHE_TTL_MINUTES` (default 60); only complete analyses (earnings and \
                    every index available) are cached. `confidence` drops from `HIGH` to `MEDIUM` without market \
                    data.""")
    @ApiResponse(responseCode = "200", description = "The analysis",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = AnalysisResponse.class),
                    examples = @ExampleObject(name = "AAPL", ref = EXAMPLE_ANALYSIS)))
    @ApiResponse(responseCode = "400", description = "Invalid ticker format",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "invalid ticker", ref = EXAMPLE_INVALID_TICKER)))
    @ApiResponse(responseCode = "404", description = "The provider has no data for this ticker",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "unknown ticker", ref = EXAMPLE_TICKER_NOT_FOUND)))
    @ApiResponse(responseCode = "429", description = "Too many `refresh=true` requests; the cached analysis is still "
            + "available without `refresh`",
            headers = @Header(name = RETRY_AFTER, description = RETRY_AFTER_DESCRIPTION,
                    schema = @Schema(type = "integer")),
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "refresh limit", ref = EXAMPLE_REFRESH_LIMIT)))
    @ApiResponse(responseCode = "502", description = "The language model failed or never produced a valid analysis",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "analysis failed", ref = EXAMPLE_ANALYSIS_FAILED)))
    @ApiResponse(responseCode = "503", description = "Market data provider unavailable or out of quota",
            headers = @Header(name = RETRY_AFTER, description = RETRY_AFTER_DESCRIPTION + " (when known)",
                    schema = @Schema(type = "integer")),
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = {
                            @ExampleObject(name = "unavailable", ref = EXAMPLE_MARKET_DATA_UNAVAILABLE),
                            @ExampleObject(name = "rate limited", ref = EXAMPLE_MARKET_DATA_RATE_LIMITED)}))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    AnalysisResponse analysis(@Parameter(description = TICKER_DESCRIPTION, example = "AAPL")
                              @PathVariable @Pattern(regexp = Tickers.PATTERN) String ticker,
                              @Parameter(description = """
                                      `true` = write a new analysis even if one is cached (a new language model \
                                      call on the cached market data) and replace the cached one. Limited to 10 per \
                                      hour in total, then `429`.""")
                              @RequestParam(defaultValue = "false") boolean refresh) {
        String normalized = Tickers.normalize(ticker);
        return AnalysisResponse.from(refresh ? analysisService.refresh(normalized) : analysisService.analyze(normalized));
    }

    /** The stored analyses of the ticker, newest first. No provider or LLM call: only what was recorded. */
    @GetMapping("/{ticker}/history")
    @Operation(summary = "Analysis history",
            description = """
                    Every analysis generated for the ticker, newest first: by a request that was not served from the \
                    cache (`ON_DEMAND`, including `refresh=true`) and by the watchlist schedule (`SCHEDULED`). \
                    Cached answers are not new analyses and are not repeated here. Each entry has the headline \
                    values of the analysis at that time; the full analysis is only available for the latest one, \
                    from `GET /api/v1/analysis/{ticker}`. Empty when the ticker was never analysed.""")
    @ApiResponse(responseCode = "200", description = "The history",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = AnalysisHistoryResponse.class),
                    examples = @ExampleObject(name = "AAPL", ref = EXAMPLE_ANALYSIS_HISTORY)))
    @ApiResponse(responseCode = "400", description = "Invalid ticker format, or `limit` outside 1–365",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = {
                            @ExampleObject(name = "invalid ticker", ref = EXAMPLE_INVALID_TICKER),
                            @ExampleObject(name = "invalid limit", ref = EXAMPLE_INVALID_HISTORY_LIMIT)}))
    @ApiResponse(responseCode = "503", description = "Database unavailable",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "storage unavailable", ref = EXAMPLE_STORAGE_UNAVAILABLE)))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    AnalysisHistoryResponse history(@Parameter(description = TICKER_DESCRIPTION, example = "AAPL")
                                    @PathVariable @Pattern(regexp = Tickers.PATTERN) String ticker,
                                    @Parameter(description = "Most entries to return, 1–365")
                                    @RequestParam(defaultValue = "30") @Min(1) @Max(AnalysisHistory.MAX_LIMIT)
                                    int limit) {
        String normalized = Tickers.normalize(ticker);
        return AnalysisHistoryResponse.from(normalized, history.recent(normalized, limit));
    }
}
