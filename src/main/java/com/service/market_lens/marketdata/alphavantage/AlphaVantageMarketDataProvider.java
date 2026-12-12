package com.service.market_lens.marketdata.alphavantage;

import com.service.market_lens.marketdata.CompanyFundamentals;
import com.service.market_lens.marketdata.EarningsReport;
import com.service.market_lens.marketdata.IndexSnapshot;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.BalanceReport;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.CashFlowReport;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.EarningsResponse;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.GlobalQuoteResponse;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.IncomeReport;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.SmaResponse;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.StatementsResponse;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.SymbolSearchResponse;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageDtos.TimeSeriesDailyResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.jspecify.annotations.Nullable;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * {@link MarketDataProvider} backed by Alpha Vantage's free tier.
 * <p>
 * Every call goes through {@link #query}: retry → throttle → circuit breaker → HTTP GET → HTTP-status mapping → body
 * classification ({@link AlphaVantageResponses}) → DTO. Mapping to domain records is delegated to
 * {@link AlphaVantageMapper}.
 * <p>
 * Resilience (Resilience4j, instances named {@code alphavantage} in {@code resilience4j.*}): only
 * {@link TransientFailure}s — HTTP 5xx, timeouts, connection failures — are retried (with backoff) and counted by the
 * circuit breaker. Each attempt waits for its own throttle slot, so a retry never bursts. While the circuit is open,
 * calls fail at once with {@link ProviderUnavailableException} without waiting for a slot. The throttle sits
 * <em>outside</em> the circuit breaker: queueing for a slot is not the vendor being slow.
 * <p>
 * Request cost (free tier: 25/day): fundamentals 5, earnings 2, each index 2. The quote is fetched first so an
 * unknown ticker costs one request, not five.
 */
final class AlphaVantageMarketDataProvider implements MarketDataProvider {

    private static final String PROVIDER = AlphaVantageConfiguration.PROVIDER;
    private static final int SMA_PERIOD = 200;

    private final RestClient restClient;
    private final JsonMapper json;
    private final RequestThrottle throttle;
    private final Retry retry;
    private final CircuitBreaker circuitBreaker;
    private final Clock clock;

    AlphaVantageMarketDataProvider(RestClient restClient, JsonMapper json, RequestThrottle throttle, Retry retry,
                                   CircuitBreaker circuitBreaker, Clock clock) {
        this.restClient = Objects.requireNonNull(restClient);
        this.json = Objects.requireNonNull(json);
        this.throttle = Objects.requireNonNull(throttle);
        this.retry = Objects.requireNonNull(retry);
        this.circuitBreaker = Objects.requireNonNull(circuitBreaker);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public CompanyFundamentals getFundamentals(String ticker) {
        var quote = query(ticker, GlobalQuoteResponse.class, "function", "GLOBAL_QUOTE", "symbol", ticker);
        var search = query(ticker, SymbolSearchResponse.class, "function", "SYMBOL_SEARCH", "keywords", ticker);
        StatementsResponse<IncomeReport> income =
                query(ticker, new TypeReference<>() { }, "function", "INCOME_STATEMENT", "symbol", ticker);
        StatementsResponse<BalanceReport> balance =
                query(ticker, new TypeReference<>() { }, "function", "BALANCE_SHEET", "symbol", ticker);
        StatementsResponse<CashFlowReport> cashFlow =
                query(ticker, new TypeReference<>() { }, "function", "CASH_FLOW", "symbol", ticker);
        return AlphaVantageMapper.toFundamentals(ticker, search, quote, income, balance, cashFlow, clock.instant());
    }

    @Override
    public List<EarningsReport> getRecentEarnings(String ticker, int count) {
        if (count < 1) {
            throw new IllegalArgumentException("count must be at least 1, was " + count);
        }
        var earnings = query(ticker, EarningsResponse.class, "function", "EARNINGS", "symbol", ticker);
        StatementsResponse<IncomeReport> income =
                query(ticker, new TypeReference<>() { }, "function", "INCOME_STATEMENT", "symbol", ticker);
        return AlphaVantageMapper.toEarnings(ticker, earnings, income, count);
    }

    /** Names are left {@code null}; display names for the ETF proxies come from configuration (Phase 4). */
    @Override
    public List<IndexSnapshot> getIndices(List<String> symbols) {
        return symbols.stream()
                .map(symbol -> {
                    var series = query(symbol, TimeSeriesDailyResponse.class,
                            "function", "TIME_SERIES_DAILY", "symbol", symbol, "outputsize", "compact");
                    var sma = query(symbol, SmaResponse.class,
                            "function", "SMA", "symbol", symbol, "interval", "daily",
                            "time_period", String.valueOf(SMA_PERIOD), "series_type", "close");
                    return AlphaVantageMapper.toIndexSnapshot(symbol, null, series, sma);
                })
                .toList();
    }

    // ------------------------------------------------------------------ plumbing

    private <T> T query(String symbol, Class<T> type, String... params) {
        JsonNode body = fetch(symbol, params);
        return convert(body, params[1], b -> json.treeToValue(b, type));
    }

    private <T> T query(String symbol, TypeReference<T> type, String... params) {
        JsonNode body = fetch(symbol, params);
        return convert(body, params[1], b -> json.treeToValue(b, json.constructType(type)));
    }

    /**
     * One GET to {@code /query}. Parameters go in as URI <em>variables</em> ({@code ?function={function}}), so
     * Spring encodes their values fully; the API key is added later by {@link ApiKeyInterceptor}.
     *
     * @param params alternating name, value; the first pair must be {@code function}
     */
    private JsonNode fetch(String symbol, String... params) {
        Map<String, String> vars = new LinkedHashMap<>();
        for (int i = 0; i < params.length; i += 2) {
            vars.put(params[i], params[i + 1]);
        }
        String function = vars.get("function");
        String template = vars.keySet().stream()
                .map(name -> name + "={" + name + "}")
                .collect(Collectors.joining("&", "/query?", ""));

        String raw = resilient(function, () -> exchange(template, vars, function));

        JsonNode body;
        try {
            body = raw == null ? null : json.readTree(raw);
        } catch (JacksonException e) {
            throw new ProviderUnavailableException(PROVIDER, "unreadable response for " + function, e);
        }
        AlphaVantageResponses.check(function, symbol, body);
        return body;
    }

    /**
     * Runs one exchange with retry and circuit breaker; see the class comment for the order.
     *
     * @throws ProviderUnavailableException when retries are exhausted or the circuit is open
     */
    private String resilient(String function, Supplier<String> exchange) {
        try {
            return retry.executeSupplier(() -> {
                failFastIfOpen();
                throttle.acquire();
                try {
                    return circuitBreaker.executeSupplier(exchange);
                } catch (TransientFailure e) {
                    if (isOpen(circuitBreaker)) { // this failure opened the circuit: don't wait for a doomed retry
                        throw e.failure();
                    }
                    throw e;
                }
            });
        } catch (TransientFailure e) {
            throw e.failure();
        } catch (CallNotPermittedException e) {
            throw new ProviderUnavailableException(PROVIDER, "circuit breaker open, not calling " + function, null);
        }
    }

    /**
     * Fails before waiting for a throttle slot that would not be used. Asks the circuit breaker itself (rather than
     * reading its state) and hands the permission back: asking is what moves an OPEN circuit to HALF_OPEN once its wait
     * is over, so a state check alone would keep the circuit open forever.
     */
    private void failFastIfOpen() {
        if (!circuitBreaker.tryAcquirePermission()) {
            throw CallNotPermittedException.createCallNotPermittedException(circuitBreaker);
        }
        circuitBreaker.releasePermission(); // the call below acquires its own
    }

    private static boolean isOpen(CircuitBreaker circuitBreaker) {
        var state = circuitBreaker.getState();
        return state == CircuitBreaker.State.OPEN || state == CircuitBreaker.State.FORCED_OPEN;
    }

    /**
     * The HTTP GET itself. Failures worth retrying (5xx, timeouts, connection failures) are thrown as
     * {@link TransientFailure}; a 429 or another 4xx fails at once.
     */
    private String exchange(String template, Map<String, String> vars, String function) {
        try {
            return restClient.get()
                    .uri(template, vars)
                    .retrieve()
                    .onStatus(status -> status.value() == HttpStatus.TOO_MANY_REQUESTS.value(), (request, response) -> {
                        throw new ProviderRateLimitedException(PROVIDER, retryAfter(response.getHeaders().getFirst("Retry-After")));
                    })
                    .onStatus(HttpStatusCode::is5xxServerError, (request, response) -> {
                        throw new TransientFailure(new ProviderUnavailableException(PROVIDER,
                                "HTTP " + response.getStatusCode().value() + " for " + function, null));
                    })
                    .onStatus(HttpStatusCode::isError, (request, response) -> {
                        throw new ProviderUnavailableException(PROVIDER,
                                "HTTP " + response.getStatusCode().value() + " for " + function, null);
                    })
                    .body(String.class);
        } catch (ResourceAccessException e) {
            // timeouts and connection failures: worth another attempt
            throw new TransientFailure(requestFailed(function, e));
        } catch (RestClientException e) {
            throw requestFailed(function, e);
        }
    }

    /**
     * Only the root cause's class name goes into the message (e.g. "HttpTimeoutException"), never its text, so a URL
     * (which carries the API key) can never end up in a log line.
     */
    private static ProviderUnavailableException requestFailed(String function, RestClientException e) {
        return new ProviderUnavailableException(PROVIDER, "request failed for " + function + " ("
                + NestedExceptionUtils.getMostSpecificCause(e).getClass().getSimpleName() + ")", e);
    }

    private interface Converter<T> {
        T convert(JsonNode body);
    }

    private static <T> T convert(JsonNode body, String function, Converter<T> converter) {
        try {
            return converter.convert(body);
        } catch (JacksonException e) {
            throw new ProviderUnavailableException(PROVIDER, "unexpected response shape for " + function, e);
        }
    }

    /** {@code Retry-After} in seconds; the HTTP-date form and junk are ignored ({@code null}). */
    static @Nullable Duration retryAfter(@Nullable String header) {
        if (header == null) {
            return null;
        }
        try {
            long seconds = Long.parseLong(header.strip());
            return seconds >= 0 ? Duration.ofSeconds(seconds) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
