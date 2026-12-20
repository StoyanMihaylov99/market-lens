package com.service.market_lens.api;

import com.service.market_lens.ai.LlmException;
import com.service.market_lens.analysis.RefreshRateLimitedException;
import com.service.market_lens.marketdata.MarketDataException;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.watchlist.WatchlistFullException;
import com.service.market_lens.watchlist.WatchlistNotFoundException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.time.Duration;

/**
 * The single place where exceptions become HTTP responses, as RFC 9457 {@link ProblemDetail}
 * ({@code application/problem+json}).
 * <p>
 * Spring MVC's own exceptions (validation → 400, unknown path → 404, wrong method → 405, ...) are handled by
 * {@link ResponseEntityExceptionHandler}. Domain failures are mapped here. Details never contain vendor URLs or keys,
 * and provider outages are described generically: the client cannot act on vendor internals.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    /** Message of the {@link SQLException} HikariCP throws for any call on a connection that was closed. */
    private static final String HIKARI_CONNECTION_CLOSED = "Connection is closed";

    @ExceptionHandler(MarketDataException.class)
    ResponseEntity<ProblemDetail> marketData(MarketDataException exception) {
        return switch (exception) {
            case TickerNotFoundException e -> problem(HttpStatus.NOT_FOUND, "Ticker not found",
                    "No market data found for ticker '" + e.ticker() + "'.", null);
            case ProviderRateLimitedException e -> {
                log.warn("{}", e.getMessage());
                yield problem(HttpStatus.SERVICE_UNAVAILABLE, "Market data rate limit reached",
                        "The market data provider's request limit has been reached. Try again later.",
                        e.retryAfter().map(ApiExceptionHandler::wholeSecondsRoundedUp).orElse(null));
            }
            case ProviderUnavailableException e -> {
                log.warn("{}", e.getMessage(), e.getCause());
                yield problem(HttpStatus.SERVICE_UNAVAILABLE, "Market data unavailable",
                        "The market data provider is not responding. Try again later.", null);
            }
        };
    }

    /** The LLM failed or kept returning invalid output: an upstream problem, so 502. Details stay in the log. */
    @ExceptionHandler(LlmException.class)
    ResponseEntity<ProblemDetail> llm(LlmException exception) {
        log.warn("Analysis failed: {}", exception.getMessage(), exception.getCause());
        return problem(HttpStatus.BAD_GATEWAY, "Analysis failed",
                "The language model did not produce a valid analysis. Try again later.", null);
    }

    /** Too many {@code ?refresh=true}: the client's own doing, so 429 (unlike a provider rate limit, which is 503). */
    @ExceptionHandler(RefreshRateLimitedException.class)
    ResponseEntity<ProblemDetail> refreshLimited(RefreshRateLimitedException exception) {
        return problem(HttpStatus.TOO_MANY_REQUESTS, "Refresh limit reached",
                "Too many analysis refreshes. Request the analysis without refresh to get the cached one, "
                        + "or try again later.",
                wholeSecondsRoundedUp(exception.retryAfter()));
    }

    @ExceptionHandler(WatchlistNotFoundException.class)
    ResponseEntity<ProblemDetail> watchlistNotFound(WatchlistNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, "Watchlist not found",
                "No watchlist with id '" + exception.id() + "'.", null);
    }

    /** The list's current size is the conflict: removing a ticker first makes the same request succeed. */
    @ExceptionHandler(WatchlistFullException.class)
    ResponseEntity<ProblemDetail> watchlistFull(WatchlistFullException exception) {
        return problem(HttpStatus.CONFLICT, "Watchlist full",
                "A watchlist holds at most " + exception.maxTickers() + " tickers. Remove one first.", null);
    }

    /**
     * Database failures. Losing the connection is 503: no connection within
     * {@code spring.datasource.hikari.connection-timeout}, or a pooled connection that broke mid-request (then even
     * the rollback fails, so the exception type alone doesn't tell). Only watchlists and the history need the
     * database; analyses go on without being recorded ({@code AnalysisHistory}). Anything else is a bug: 500.
     */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ProblemDetail> storage(Exception exception) {
        if (!isConnectionFailure(exception)) {
            return unexpected(exception);
        }
        log.warn("Database unavailable: {}", exception.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Storage unavailable",
                "The database is not responding. Try again later.", null);
    }

    /**
     * Whether the database connection is gone, judged from the cause chain: SQLSTATE class {@code 08} (connection
     * exception) or {@code 57} (operator intervention, e.g. PostgreSQL's {@code 57P01} when the server shuts down), or
     * HikariCP's closed-connection error, which has no SQLSTATE. The last one is what a request sees when its
     * connection broke mid-transaction: the rollback fails too, and Spring throws that instead of the original error.
     */
    static boolean isConnectionFailure(Throwable exception) {
        if (exception instanceof CannotCreateTransactionException
                || exception instanceof DataAccessResourceFailureException) {
            return true;
        }
        for (Throwable t = exception; t != null; t = t.getCause()) {
            if (t instanceof SQLTransientConnectionException || t instanceof SQLNonTransientConnectionException) {
                return true;
            }
            if (t instanceof SQLException sql) {
                String state = sql.getSQLState();
                if (state == null ? HIKARI_CONNECTION_CLOSED.equals(sql.getMessage())
                        : state.startsWith("08") || state.startsWith("57")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code Retry-After} is in whole seconds; round up so obeying clients never retry too early. At least 1. */
    private static String wholeSecondsRoundedUp(Duration delay) {
        long millis = Math.max(0, delay.toMillis());
        return String.valueOf(Math.max(1, (millis + 999) / 1000));
    }

    /** Last resort: log the cause, but never send stack traces or internal messages to the client. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception exception) {
        log.error("Unhandled exception", exception);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", "An unexpected error occurred.", null);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String title, String detail,
                                                         @Nullable String retryAfterSeconds) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setTitle(title);
        var response = ResponseEntity.status(status);
        if (retryAfterSeconds != null) {
            response.header(HttpHeaders.RETRY_AFTER, retryAfterSeconds);
        }
        return response.body(body);
    }
}
