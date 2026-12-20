package com.service.market_lens.api;

import com.service.market_lens.ai.LlmException;
import com.service.market_lens.analysis.Analysis;
import com.service.market_lens.analysis.AnalysisHistory;
import com.service.market_lens.analysis.AnalysisRecord;
import com.service.market_lens.analysis.AnalysisService;
import com.service.market_lens.analysis.AnalysisTestData;
import com.service.market_lens.analysis.AnalysisTrigger;
import com.service.market_lens.analysis.RefreshRateLimitedException;
import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.marketdata.TickerNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Web layer only (@WebMvcTest): controller + ApiExceptionHandler, service mocked. */
@WebMvcTest(AnalysisController.class)
class AnalysisControllerTest {

    private static final String URL = "/api/v1/analysis/{ticker}";
    private static final Instant GENERATED = Instant.parse("2026-12-03T10:00:00Z");

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    AnalysisService service;

    @MockitoBean
    AnalysisHistory history;

    private static Analysis analysis(Recommendation chosen, String reason) {
        return new Analysis(AnalysisTestData.apple(), AnalysisTestData.market(),
                AnalysisTestData.narrative(chosen, reason), GENERATED);
    }

    @Test
    void returnsCodeNumbersAndLlmText() {
        when(service.analyze("AAPL")).thenReturn(analysis(Recommendation.HOLD, ""));

        assertThat(mvc.get().uri(URL, "aapl"))
                .hasStatusOk()
                .hasContentType(MediaType.APPLICATION_JSON)
                .bodyJson()
                .hasPathSatisfying("$.ticker", v -> v.assertThat().isEqualTo("AAPL"))
                .hasPathSatisfying("$.recommendation", v -> v.assertThat().isEqualTo("HOLD"))
                .hasPathSatisfying("$.baseRecommendation", v -> v.assertThat().isEqualTo("HOLD"))
                .hasPathSatisfying("$.deviationReason", v -> v.assertThat().isNull())
                .hasPathSatisfying("$.confidence", v -> v.assertThat().isEqualTo("HIGH"))
                .hasPathSatisfying("$.score", v -> v.assertThat().asNumber().isEqualTo(63))
                .hasPathSatisfying("$.metrics.priceToEarnings", v -> v.assertThat().asNumber().isEqualTo(38.6537))
                .hasPathSatisfying("$.earnings.epsOutcome", v -> v.assertThat().isEqualTo("BEAT"))
                .hasPathSatisfying("$.rules.length()", v -> v.assertThat().asNumber().isEqualTo(6))
                .hasPathSatisfying("$.market.overallTrend", v -> v.assertThat().isEqualTo("DOWNTREND"))
                .hasPathSatisfying("$.market.unavailable[0]", v -> v.assertThat().isEqualTo("QQQ"))
                .hasPathSatisfying("$.bullishFactors[0]", v -> v.assertThat().isEqualTo("Net margin 27.60% is high"))
                .hasPathSatisfying("$.risks.length()", v -> v.assertThat().asNumber().isEqualTo(1))
                .hasPathSatisfying("$.marketContext", v -> v.assertThat().asString().contains("downtrend"))
                .hasPathSatisfying("$.summary", v -> v.assertThat().isEqualTo("Profitable and growing, but expensive."))
                .hasPathSatisfying("$.dataAsOf", v -> v.assertThat().isEqualTo("2026-11-20T12:00:00Z"))
                .hasPathSatisfying("$.generatedAt", v -> v.assertThat().isEqualTo("2026-12-03T10:00:00Z"))
                .hasPathSatisfying("$.disclaimer", v -> v.assertThat().asString().contains("Not financial advice"));
        verify(service).analyze("AAPL");
    }

    @Test
    void deviationIsShownWithItsReason() {
        when(service.analyze("AAPL")).thenReturn(analysis(Recommendation.BUY, "EPS beat and 11.72% growth"));

        assertThat(mvc.get().uri(URL, "AAPL"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.recommendation", v -> v.assertThat().isEqualTo("BUY"))
                .hasPathSatisfying("$.baseRecommendation", v -> v.assertThat().isEqualTo("HOLD"))
                .hasPathSatisfying("$.deviationReason", v -> v.assertThat().isEqualTo("EPS beat and 11.72% growth"));
    }

    @Test
    void llmFailureIs502WithoutDetails() {
        when(service.analyze("AAPL")).thenThrow(new LlmException("No valid AnalysisNarrative after 3 attempts", null));

        assertThat(mvc.get().uri(URL, "AAPL"))
                .hasStatus(502)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .hasPathSatisfying("$.title", v -> v.assertThat().isEqualTo("Analysis failed"))
                .hasPathSatisfying("$.detail", v -> v.assertThat().asString().doesNotContain("AnalysisNarrative"));
    }

    @Test
    void unknownTickerIs404() {
        when(service.analyze("NOPE")).thenThrow(new TickerNotFoundException("NOPE"));

        assertThat(mvc.get().uri(URL, "NOPE")).hasStatus(404);
    }

    @Test
    void invalidTickerIs400WithoutCallingTheService() {
        assertThat(mvc.get().uri(URL, "<script>")).hasStatus(400);
        verify(service, never()).analyze(anyString());
    }

    @Test
    void confidenceIsTheAnalysisOneNotTheScoreOne() {
        // no market context: the score's HIGH becomes MEDIUM in the response (D8)
        when(service.analyze("AAPL")).thenReturn(new Analysis(AnalysisTestData.apple(), null,
                AnalysisTestData.narrative(Recommendation.HOLD, ""), GENERATED));

        assertThat(mvc.get().uri(URL, "AAPL"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.confidence", v -> v.assertThat().isEqualTo("MEDIUM"))
                .hasPathSatisfying("$.market", v -> v.assertThat().isNull());
    }

    @Test
    void refreshTrueBypassesTheCachedAnalysis() {
        when(service.refresh("AAPL")).thenReturn(analysis(Recommendation.HOLD, ""));

        assertThat(mvc.get().uri(URL + "?refresh=true", "aapl")).hasStatusOk();
        verify(service).refresh("AAPL");
        verify(service, never()).analyze(anyString());
    }

    @Test
    void tooManyRefreshesIs429WithRetryAfter() {
        when(service.refresh("AAPL")).thenThrow(new RefreshRateLimitedException(Duration.ofMinutes(10)));

        assertThat(mvc.get().uri(URL + "?refresh=true", "AAPL"))
                .hasStatus(429)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .hasHeader("Retry-After", "600")
                .bodyJson()
                .hasPathSatisfying("$.title", v -> v.assertThat().isEqualTo("Refresh limit reached"));
    }

    @Test
    void invalidRefreshValueIs400() {
        assertThat(mvc.get().uri(URL + "?refresh=maybe", "AAPL")).hasStatus(400);
        verify(service, never()).refresh(anyString());
    }

    private static AnalysisRecord record(Recommendation recommendation, AnalysisTrigger trigger, String generatedAt) {
        return new AnalysisRecord("AAPL", trigger, recommendation, Recommendation.HOLD, Confidence.HIGH, 63,
                new BigDecimal("1.0000"), new BigDecimal("271.49"), true, "Profitable and growing, but expensive.",
                Instant.parse("2026-12-03T09:00:00Z"), Instant.parse(generatedAt));
    }

    @Test
    void historyListsTheStoredAnalysesAsTheServiceReturnsThem() {
        when(history.recent("AAPL", 30)).thenReturn(List.of(
                record(Recommendation.BUY, AnalysisTrigger.SCHEDULED, "2026-12-04T22:30:00Z"),
                record(Recommendation.HOLD, AnalysisTrigger.ON_DEMAND, "2026-12-03T10:00:00Z")));

        assertThat(mvc.get().uri(URL + "/history", "aapl"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.ticker", v -> v.assertThat().isEqualTo("AAPL"))
                .hasPathSatisfying("$.entries.length()", v -> v.assertThat().asNumber().isEqualTo(2))
                .hasPathSatisfying("$.entries[0].recommendation", v -> v.assertThat().isEqualTo("BUY"))
                .hasPathSatisfying("$.entries[0].baseRecommendation", v -> v.assertThat().isEqualTo("HOLD"))
                .hasPathSatisfying("$.entries[0].trigger", v -> v.assertThat().isEqualTo("SCHEDULED"))
                .hasPathSatisfying("$.entries[0].generatedAt", v -> v.assertThat().isEqualTo("2026-12-04T22:30:00Z"))
                .hasPathSatisfying("$.entries[0].price", v -> v.assertThat().asNumber().isEqualTo(271.49))
                .hasPathSatisfying("$.entries[1].trigger", v -> v.assertThat().isEqualTo("ON_DEMAND"))
                .hasPathSatisfying("$.disclaimer", v -> v.assertThat().asString().contains("Not financial advice"));
    }

    @Test
    void historyOfANeverAnalysedTickerIsEmpty() {
        when(history.recent("MSFT", 30)).thenReturn(List.of());

        assertThat(mvc.get().uri(URL + "/history", "MSFT"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.entries", v -> v.assertThat().asArray().isEmpty());
    }

    @Test
    void historyLimitIsPassedOn() {
        when(history.recent("AAPL", 5)).thenReturn(List.of());

        assertThat(mvc.get().uri(URL + "/history?limit=5", "AAPL")).hasStatusOk();
        verify(history).recent("AAPL", 5);
    }

    @Test
    void historyRejectsALimitOutsideTheRangeAndAnInvalidTicker() {
        assertThat(mvc.get().uri(URL + "/history?limit=0", "AAPL")).hasStatus(400);
        assertThat(mvc.get().uri(URL + "/history?limit=366", "AAPL")).hasStatus(400);
        assertThat(mvc.get().uri(URL + "/history", "AA PL")).hasStatus(400);
        verify(history, never()).recent(anyString(), anyInt());
    }
}
