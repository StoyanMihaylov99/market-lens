package com.service.market_lens.watchlist;

import com.service.market_lens.StubMarketData;
import com.service.market_lens.TestDatabase;
import com.service.market_lens.ai.StructuredOutputClient;
import com.service.market_lens.analysis.AnalysisNarrative;
import com.service.market_lens.analysis.AnalysisTestData;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.marketdata.VendorAdapter;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.UnsupportedEncodingException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * The phase's exit criterion as a test: a watchlist of three tickers, analysed by the scheduled job (called directly,
 * not waited for), and the history endpoint showing the results over time. The whole application on PostgreSQL;
 * the vendor adapter and the LLM are mocked, Redis is absent (the cache is bypassed).
 */
@SpringBootTest(properties = {
        "marketlens.market-data.provider=stub",
        "marketlens.market-context.indices[0].symbol=SPY",
        "marketlens.market-context.indices[0].name=S&P 500 (SPY)",
        "spring.data.redis.port=1"})   // nothing listens there: every analysis is generated, none served from a cache
@AutoConfigureMockMvc
@Import({StubMarketData.class, TestDatabase.class})
@Testcontainers(disabledWithoutDocker = true)
class WatchlistIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvcTester mvc;

    @Autowired
    @VendorAdapter
    MarketDataProvider vendor;

    @Autowired
    ScheduledWatchlistAnalysis job;

    @Autowired
    JdbcClient jdbc;

    @MockitoBean
    StructuredOutputClient llm;

    @BeforeEach
    void setUp() {
        jdbc.sql("truncate watchlist, analysis_record cascade").update(); // the database is shared by the test JVM
        StubMarketData.answerFromFixtures(vendor);
        when(vendor.getFundamentals("PLUG")).thenReturn(AlphaVantageFixtures.fundamentals("PLUG"));
        when(vendor.getRecentEarnings("PLUG", 8)).thenReturn(AlphaVantageFixtures.earnings("PLUG", 8));
        when(vendor.getFundamentals("XYZQ")).thenThrow(new TickerNotFoundException("XYZQ"));
        answer(Recommendation.HOLD);
    }

    /** What the mocked model writes (for every company; the mock skips the guards). */
    private void answer(Recommendation recommendation) {
        when(llm.generate(anyString(), anyString(), eq(AnalysisNarrative.class), any()))
                .thenReturn(AnalysisTestData.narrative(recommendation,
                        recommendation == Recommendation.HOLD ? "" : "EPS beat and 11.72% growth"));
    }

    private JsonNode json(MockMvcTester.MockMvcRequestBuilder request, int status) {
        var result = request.exchange();
        assertThat(result.getResponse().getStatus()).as(result.getResponse()::toString).isEqualTo(status);
        try {
            return JSON.readTree(result.getResponse().getContentAsString());
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void watchedTickersAreAnalysedOnScheduleAndTheHistoryShowsEachRun() {
        String id = json(mvc.post().uri("/api/v1/watchlists").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Demo\"}"), 201).path("id").asString();
        for (String ticker : new String[] {"aapl", "PLUG", "XYZQ"}) {
            json(mvc.put().uri("/api/v1/watchlists/{id}/tickers/{ticker}", id, ticker), 200);
        }
        assertThat(json(mvc.get().uri("/api/v1/watchlists/{id}", id), 200).path("tickers").findValuesAsString("ticker"))
                .containsExactly("AAPL", "PLUG", "XYZQ");

        // first run: XYZQ is unknown to the provider, the other two are analysed
        assertThat(job.run()).isEqualTo(new ScheduledWatchlistAnalysis.Result(2, 1, 0));
        // a client asks in between (no cache: a new analysis, recorded as on demand)
        json(mvc.get().uri("/api/v1/analysis/AAPL"), 200);
        // second run: the model now moves AAPL one step up
        answer(Recommendation.BUY);
        assertThat(job.run()).isEqualTo(new ScheduledWatchlistAnalysis.Result(2, 1, 0));

        JsonNode apple = json(mvc.get().uri("/api/v1/analysis/{ticker}/history", "AAPL"), 200);
        assertThat(apple.path("entries").findValuesAsString("trigger"))
                .containsExactly("SCHEDULED", "ON_DEMAND", "SCHEDULED");
        assertThat(apple.path("entries").findValuesAsString("recommendation")).containsExactly("BUY", "HOLD", "HOLD");
        assertThat(apple.path("entries").findValuesAsString("baseRecommendation")).containsOnly("HOLD");
        assertThat(apple.path("entries").get(0).path("score").asInt()).isEqualTo(63);

        JsonNode plug = json(mvc.get().uri("/api/v1/analysis/{ticker}/history?limit=1", "plug"), 200);
        assertThat(plug.path("ticker").asString()).isEqualTo("PLUG");
        assertThat(plug.path("entries")).hasSize(1);

        assertThat(json(mvc.get().uri("/api/v1/analysis/{ticker}/history", "XYZQ"), 200).path("entries")).isEmpty();
    }

    @Test
    void deletingTheWatchlistStopsTheScheduleButKeepsTheHistory() {
        String id = json(mvc.post().uri("/api/v1/watchlists").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Demo\"}"), 201).path("id").asString();
        json(mvc.put().uri("/api/v1/watchlists/{id}/tickers/AAPL", id), 200);
        job.run();

        assertThat(mvc.delete().uri("/api/v1/watchlists/{id}", id)).hasStatus(204);

        assertThat(job.run()).isEqualTo(new ScheduledWatchlistAnalysis.Result(0, 0, 0));
        assertThat(json(mvc.get().uri("/api/v1/analysis/AAPL/history"), 200).path("entries")).hasSize(1);
        assertThat(mvc.get().uri("/api/v1/watchlists/{id}", id)).hasStatus(404);
        assertThat(json(mvc.get().uri("/api/v1/watchlists"), 200)).isEmpty();
    }
}
