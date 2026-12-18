package com.service.market_lens.api;

import com.service.market_lens.ai.LlmException;
import com.service.market_lens.analysis.AnalysisService;
import com.service.market_lens.analysis.FundamentalsService;
import com.service.market_lens.analysis.MarketContextService;
import com.service.market_lens.analysis.RefreshRateLimitedException;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Each problem example in the OpenAPI document is exactly what {@link ApiExceptionHandler} answers in that situation,
 * so the documented errors can't drift from the real ones.
 */
@WebMvcTest({AnalysisController.class, CompanyController.class, MarketController.class})
class ProblemExamplesTest {

    static final List<String> PROBLEM_EXAMPLES = List.of(
            "problem-invalid-ticker", "problem-ticker-not-found", "problem-market-data-unavailable",
            "problem-market-data-rate-limited", "problem-analysis-failed", "problem-refresh-limit",
            "problem-internal-error");

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FUNDAMENTALS = "/api/v1/companies/{ticker}/fundamentals";

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    AnalysisService analysis;

    @MockitoBean
    FundamentalsService fundamentals;

    @MockitoBean
    MarketContextService market;

    static Stream<Arguments> situations() {
        return Stream.of(
                situation("problem-invalid-ticker", FUNDAMENTALS, "AA PL", t -> { }),
                situation("problem-ticker-not-found", FUNDAMENTALS, "XYZQ",
                        t -> when(t.fundamentals.analyze("XYZQ")).thenThrow(new TickerNotFoundException("XYZQ"))),
                situation("problem-market-data-unavailable", FUNDAMENTALS, "AAPL",
                        t -> when(t.fundamentals.analyze("AAPL")).thenThrow(
                                new ProviderUnavailableException("alphavantage", "HTTP 500", null))),
                situation("problem-market-data-rate-limited", FUNDAMENTALS, "AAPL",
                        t -> when(t.fundamentals.analyze("AAPL")).thenThrow(
                                new ProviderRateLimitedException("alphavantage", null))),
                situation("problem-internal-error", FUNDAMENTALS, "AAPL",
                        t -> when(t.fundamentals.analyze("AAPL")).thenThrow(new IllegalStateException("bug"))),
                situation("problem-analysis-failed", "/api/v1/analysis/{ticker}", "AAPL",
                        t -> when(t.analysis.analyze("AAPL")).thenThrow(new LlmException("invalid output", null))),
                situation("problem-refresh-limit", "/api/v1/analysis/{ticker}?refresh=true", "AAPL",
                        t -> when(t.analysis.refresh(anyString())).thenThrow(
                                new RefreshRateLimitedException(Duration.ofMinutes(5)))));
    }

    private static Arguments situation(String example, String url, String ticker, Consumer<ProblemExamplesTest> setup) {
        return Arguments.of(example, url, ticker, setup);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("situations")
    void exampleIsTheHandlersAnswer(String example, String url, String ticker, Consumer<ProblemExamplesTest> setup)
            throws IOException {
        setup.accept(this);

        String body = mvc.get().uri(url, ticker).exchange().getResponse().getContentAsString();

        assertThat(JSON.readTree(body)).isEqualTo(OpenApiExamplesTest.example(example).path("value"));
    }

    @org.junit.jupiter.api.Test
    void everyProblemExampleHasASituation() {
        assertThat(situations().map(arguments -> arguments.get()[0])).containsExactlyInAnyOrderElementsOf(PROBLEM_EXAMPLES);
    }
}
