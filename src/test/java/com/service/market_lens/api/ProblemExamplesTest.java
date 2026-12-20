package com.service.market_lens.api;

import com.service.market_lens.ai.LlmException;
import com.service.market_lens.analysis.AnalysisHistory;
import com.service.market_lens.analysis.AnalysisService;
import com.service.market_lens.analysis.FundamentalsService;
import com.service.market_lens.analysis.MarketContextService;
import com.service.market_lens.analysis.RefreshRateLimitedException;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.watchlist.WatchlistFullException;
import com.service.market_lens.watchlist.WatchlistNotFoundException;
import com.service.market_lens.watchlist.WatchlistService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Each problem example in the OpenAPI document is exactly what {@link ApiExceptionHandler} answers in that situation,
 * so the documented errors can't drift from the real ones.
 */
@WebMvcTest({AnalysisController.class, CompanyController.class, MarketController.class, WatchlistController.class})
class ProblemExamplesTest {

    static final List<String> PROBLEM_EXAMPLES = List.of(
            "problem-invalid-ticker", "problem-ticker-not-found", "problem-market-data-unavailable",
            "problem-market-data-rate-limited", "problem-analysis-failed", "problem-refresh-limit",
            "problem-internal-error", "problem-invalid-request", "problem-invalid-history-limit",
            "problem-watchlist-not-found", "problem-watchlist-full", "problem-storage-unavailable");

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FUNDAMENTALS = "/api/v1/companies/{ticker}/fundamentals";
    /** The id in the watchlist examples. */
    private static final UUID WATCHLIST = UUID.fromString("0b6f8a52-3c1e-4a8e-9d55-5a4f1c2e7b90");

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    AnalysisService analysis;

    @MockitoBean
    AnalysisHistory history;

    @MockitoBean
    FundamentalsService fundamentals;

    @MockitoBean
    MarketContextService market;

    @MockitoBean
    WatchlistService watchlists;

    /** A request and the mocks' behaviour that make the handler answer with the example. */
    private record Situation(Function<MockMvcTester, MockMvcTester.MockMvcRequestBuilder> request,
                             Consumer<ProblemExamplesTest> setup) {
    }

    static Stream<Arguments> situations() {
        return Stream.of(
                situation("problem-invalid-ticker", mvc -> mvc.get().uri(FUNDAMENTALS, "AA PL"), t -> { }),
                situation("problem-ticker-not-found", mvc -> mvc.get().uri(FUNDAMENTALS, "XYZQ"),
                        t -> when(t.fundamentals.analyze("XYZQ")).thenThrow(new TickerNotFoundException("XYZQ"))),
                situation("problem-market-data-unavailable", mvc -> mvc.get().uri(FUNDAMENTALS, "AAPL"),
                        t -> when(t.fundamentals.analyze("AAPL")).thenThrow(
                                new ProviderUnavailableException("alphavantage", "HTTP 500", null))),
                situation("problem-market-data-rate-limited", mvc -> mvc.get().uri(FUNDAMENTALS, "AAPL"),
                        t -> when(t.fundamentals.analyze("AAPL")).thenThrow(
                                new ProviderRateLimitedException("alphavantage", null))),
                situation("problem-internal-error", mvc -> mvc.get().uri(FUNDAMENTALS, "AAPL"),
                        t -> when(t.fundamentals.analyze("AAPL")).thenThrow(new IllegalStateException("bug"))),
                situation("problem-analysis-failed", mvc -> mvc.get().uri("/api/v1/analysis/{ticker}", "AAPL"),
                        t -> when(t.analysis.analyze("AAPL")).thenThrow(new LlmException("invalid output", null))),
                situation("problem-refresh-limit", mvc -> mvc.get().uri("/api/v1/analysis/{ticker}?refresh=true", "AAPL"),
                        t -> when(t.analysis.refresh(anyString())).thenThrow(
                                new RefreshRateLimitedException(Duration.ofMinutes(5)))),
                situation("problem-invalid-request", mvc -> mvc.post().uri("/api/v1/watchlists")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \" \"}"), t -> { }),
                situation("problem-invalid-history-limit",
                        mvc -> mvc.get().uri("/api/v1/analysis/{ticker}/history?limit=0", "AAPL"), t -> { }),
                situation("problem-watchlist-not-found", mvc -> mvc.get().uri("/api/v1/watchlists/{id}", WATCHLIST),
                        t -> when(t.watchlists.get(WATCHLIST)).thenThrow(new WatchlistNotFoundException(WATCHLIST))),
                situation("problem-watchlist-full",
                        mvc -> mvc.put().uri("/api/v1/watchlists/{id}/tickers/{ticker}", WATCHLIST, "MSFT"),
                        t -> when(t.watchlists.addTicker(WATCHLIST, "MSFT")).thenThrow(new WatchlistFullException(25))),
                situation("problem-storage-unavailable", mvc -> mvc.get().uri("/api/v1/watchlists"),
                        t -> when(t.watchlists.findAll()).thenThrow(
                                new CannotCreateTransactionException("Could not open JPA EntityManager"))));
    }

    private static Arguments situation(String example,
                                       Function<MockMvcTester, MockMvcTester.MockMvcRequestBuilder> request,
                                       Consumer<ProblemExamplesTest> setup) {
        return Arguments.of(example, new Situation(request, setup));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("situations")
    void exampleIsTheHandlersAnswer(String example, Situation situation) throws IOException {
        situation.setup().accept(this);

        String body = situation.request().apply(mvc).exchange().getResponse().getContentAsString();

        assertThat(JSON.readTree(body)).isEqualTo(OpenApiExamplesTest.example(example).path("value"));
    }

    @org.junit.jupiter.api.Test
    void everyProblemExampleHasASituation() {
        assertThat(situations().map(arguments -> arguments.get()[0])).containsExactlyInAnyOrderElementsOf(PROBLEM_EXAMPLES);
    }
}
