package com.service.market_lens.api;

import com.service.market_lens.analysis.FundamentalsService;
import com.service.market_lens.marketdata.Tickers;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.service.market_lens.api.ApiDocs.*;

/**
 * Company endpoints. Lives in {@code api/} while the API is small (CONTEXT.md, package rule 1).
 * Ticker validation and upper-casing happen here, at the edge; errors are mapped by {@link ApiExceptionHandler}.
 */
@RestController
@RequestMapping("/api/v1/companies")
@Tag(name = "Companies", description = "Computed company data, no language model")
class CompanyController {

    private final FundamentalsService fundamentalsService;

    CompanyController(FundamentalsService fundamentalsService) {
        this.fundamentalsService = fundamentalsService;
    }

    /** Computed metrics + rule-based score. An invalid ticker is rejected with 400 before any provider call. */
    @GetMapping("/{ticker}/fundamentals")
    @Operation(summary = "Fundamentals and rule-based score",
            description = """
                    Metrics computed from the latest statements (flows are trailing twelve months, balance-sheet \
                    figures from the newest quarter), a comparison of the two latest earnings releases, and a 0–100 \
                    score from six rules: valuation, leverage, cash flow, profitability, year-over-year revenue \
                    growth and EPS surprise. A rule without inputs is skipped: it lowers `coverage` and \
                    `confidence`, not the score; `LOW` confidence gives `INSUFFICIENT_DATA`.

                    Cached per ticker for 24 h; a miss costs 7 market data requests.""")
    @ApiResponse(responseCode = "200", description = "Metrics, earnings comparison and score",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = FundamentalsResponse.class),
                    examples = @ExampleObject(name = "AAPL", ref = EXAMPLE_FUNDAMENTALS)))
    @ApiResponse(responseCode = "400", description = "Invalid ticker format",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "invalid ticker", ref = EXAMPLE_INVALID_TICKER)))
    @ApiResponse(responseCode = "404", description = "The provider has no data for this ticker",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "unknown ticker", ref = EXAMPLE_TICKER_NOT_FOUND)))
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
    FundamentalsResponse fundamentals(@Parameter(description = TICKER_DESCRIPTION, example = "AAPL")
                                      @PathVariable @Pattern(regexp = Tickers.PATTERN) String ticker) {
        return FundamentalsResponse.from(fundamentalsService.analyze(Tickers.normalize(ticker)));
    }
}
