package com.service.market_lens.api;

/**
 * Constants for the controllers' OpenAPI annotations (annotation values must be compile-time constants).
 * Example names are the files in {@code src/main/resources/openapi/examples/}, see {@link OpenApiConfiguration}.
 */
final class ApiDocs {

    static final String PROBLEM_JSON = "application/problem+json";
    static final String TICKER_DESCRIPTION =
            "Stock ticker, case-insensitive (`aapl` = `AAPL`): 1–12 letters, digits, `.` or `-`, e.g. `BRK.B`.";
    static final String RETRY_AFTER = "Retry-After";
    static final String RETRY_AFTER_DESCRIPTION = "Seconds to wait before trying again";
    static final String WATCHLIST_ID_DESCRIPTION = "The watchlist's `id`, from `POST /api/v1/watchlists`";

    private static final String EXAMPLE = "#/components/examples/";
    static final String EXAMPLE_ANALYSIS = EXAMPLE + "analysis-aapl";
    static final String EXAMPLE_FUNDAMENTALS = EXAMPLE + "fundamentals-aapl";
    static final String EXAMPLE_MARKET_OVERVIEW = EXAMPLE + "market-overview";
    static final String EXAMPLE_INVALID_TICKER = EXAMPLE + "problem-invalid-ticker";
    static final String EXAMPLE_TICKER_NOT_FOUND = EXAMPLE + "problem-ticker-not-found";
    static final String EXAMPLE_MARKET_DATA_UNAVAILABLE = EXAMPLE + "problem-market-data-unavailable";
    static final String EXAMPLE_MARKET_DATA_RATE_LIMITED = EXAMPLE + "problem-market-data-rate-limited";
    static final String EXAMPLE_ANALYSIS_FAILED = EXAMPLE + "problem-analysis-failed";
    static final String EXAMPLE_REFRESH_LIMIT = EXAMPLE + "problem-refresh-limit";
    static final String EXAMPLE_INTERNAL_ERROR = EXAMPLE + "problem-internal-error";
    static final String EXAMPLE_ANALYSIS_HISTORY = EXAMPLE + "analysis-history-aapl";
    static final String EXAMPLE_WATCHLIST = EXAMPLE + "watchlist-tech";
    static final String EXAMPLE_WATCHLISTS = EXAMPLE + "watchlists";
    static final String EXAMPLE_INVALID_REQUEST = EXAMPLE + "problem-invalid-request";
    static final String EXAMPLE_INVALID_HISTORY_LIMIT = EXAMPLE + "problem-invalid-history-limit";
    static final String EXAMPLE_WATCHLIST_NOT_FOUND = EXAMPLE + "problem-watchlist-not-found";
    static final String EXAMPLE_WATCHLIST_FULL = EXAMPLE + "problem-watchlist-full";
    static final String EXAMPLE_STORAGE_UNAVAILABLE = EXAMPLE + "problem-storage-unavailable";

    private ApiDocs() {
    }
}
