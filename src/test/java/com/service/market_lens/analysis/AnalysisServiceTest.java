package com.service.market_lens.analysis;

import com.service.market_lens.ai.LlmException;
import com.service.market_lens.ai.StructuredOutputClient;
import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Orchestration: data services mocked, real prompt builder and guard, a fake LLM that records what it was given. */
class AnalysisServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-03T10:00:00Z");

    private final FundamentalsService fundamentals = mock(FundamentalsService.class);
    private final MarketContextService market = mock(MarketContextService.class);
    private final FakeLlm llm = new FakeLlm();
    private final AnalysisHistory history = mock(AnalysisHistory.class);
    private final AnalysisService service = new AnalysisService(fundamentals, market, llm,
            new ByteArrayResource("system prompt".getBytes(StandardCharsets.UTF_8)), Clock.fixed(NOW, ZoneOffset.UTC),
            RateLimiterRegistry.of(RateLimiterConfig.custom()
                    .limitForPeriod(1).limitRefreshPeriod(Duration.ofHours(1)).timeoutDuration(Duration.ZERO).build()),
            history);

    /** Returns the scripted narratives in order, applying the caller's rules like the real client does. */
    static final class FakeLlm implements StructuredOutputClient {
        final List<AnalysisNarrative> answers = new ArrayList<>();
        final List<List<String>> ruleResults = new ArrayList<>();
        String systemPrompt;
        String userPrompt;

        @Override
        public <T> T generate(String systemPrompt, String userPrompt, Class<T> type, Function<T, List<String>> rules) {
            this.systemPrompt = systemPrompt;
            this.userPrompt = userPrompt;
            for (AnalysisNarrative answer : answers) {
                List<String> problems = rules.apply(type.cast(answer));
                ruleResults.add(problems);
                if (problems.isEmpty()) {
                    return type.cast(answer);
                }
            }
            throw new LlmException("no valid answer", null);
        }
    }

    @Test
    void combinesDataScoreAndNarrative() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());
        when(market.overview()).thenReturn(AnalysisTestData.market());
        llm.answers.add(AnalysisTestData.narrative(Recommendation.HOLD, ""));

        Analysis analysis = service.analyze("AAPL");

        assertThat(analysis.fundamentals().score().value()).isEqualTo(63);
        assertThat(analysis.market()).isNotNull();
        assertThat(analysis.narrative().recommendation()).isEqualTo(Recommendation.HOLD);
        assertThat(analysis.generatedAt()).isEqualTo(NOW);
        assertThat(llm.systemPrompt).isEqualTo("system prompt");
        assertThat(llm.userPrompt).contains("Company: AAPL", "Score: 63/100", "S&P 500 (SPY): DOWNTREND");
    }

    @Test
    void guardRejectsATwoStepMoveAndAcceptsTheRetry() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple()); // base HOLD
        when(market.overview()).thenReturn(AnalysisTestData.market());
        llm.answers.add(AnalysisTestData.narrative(Recommendation.INSUFFICIENT_DATA, "because"));
        llm.answers.add(AnalysisTestData.narrative(Recommendation.BUY, "Growth 11.72% and an EPS beat"));

        Analysis analysis = service.analyze("AAPL");

        assertThat(llm.ruleResults.getFirst()).singleElement().asString().contains("reserved");
        assertThat(analysis.narrative().recommendation()).isEqualTo(Recommendation.BUY);
    }

    @Test
    void marketFailureDegradesToNoMarketContext() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());
        when(market.overview()).thenThrow(new ProviderRateLimitedException("test", null));
        llm.answers.add(AnalysisTestData.narrative(Recommendation.HOLD, ""));

        Analysis analysis = service.analyze("AAPL");

        assertThat(analysis.market()).isNull();
        assertThat(llm.userPrompt).contains("Market data unavailable.");
        assertThat(analysis.fundamentals().score().confidence()).isEqualTo(Confidence.HIGH);
        assertThat(analysis.confidence()).as("lowered without the market backdrop").isEqualTo(Confidence.MEDIUM);
        assertThat(analysis.complete()).as("degraded, so not cached").isFalse();
    }

    @Test
    void refreshGeneratesANewAnalysis() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());
        when(market.overview()).thenReturn(AnalysisTestData.completeMarket());
        llm.answers.add(AnalysisTestData.narrative(Recommendation.HOLD, ""));

        Analysis analysis = service.refresh("AAPL");

        assertThat(analysis.narrative().recommendation()).isEqualTo(Recommendation.HOLD);
        assertThat(analysis.complete()).isTrue();
    }

    @Test
    void refreshIsRateLimitedBeforeAnyWorkIsDone() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());
        when(market.overview()).thenReturn(AnalysisTestData.completeMarket());
        llm.answers.add(AnalysisTestData.narrative(Recommendation.HOLD, ""));
        service.refresh("AAPL"); // the one permit of this test's limiter
        llm.userPrompt = null;

        assertThatThrownBy(() -> service.refresh("AAPL"))
                .isInstanceOfSatisfying(RefreshRateLimitedException.class,
                        e -> assertThat(e.retryAfter()).isEqualTo(Duration.ofHours(1)));
        assertThat(llm.userPrompt).as("no LLM call for a rejected refresh").isNull();
    }

    @Test
    void plainAnalyzeIsNotRateLimited() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());
        when(market.overview()).thenReturn(AnalysisTestData.completeMarket());
        llm.answers.add(AnalysisTestData.narrative(Recommendation.HOLD, ""));

        service.analyze("AAPL");
        service.analyze("AAPL");
        assertThat(service.refresh("AAPL")).isNotNull();
    }

    @Test
    void fundamentalsFailurePropagatesUnchanged() {
        var notFound = new TickerNotFoundException("NOPE");
        when(fundamentals.analyze("NOPE")).thenThrow(notFound);
        when(market.overview()).thenReturn(AnalysisTestData.market());

        assertThatThrownBy(() -> service.analyze("NOPE")).isSameAs(notFound);
        assertThat(llm.userPrompt).isNull(); // the LLM is never called
    }

    @Test
    void fundamentalsFailureCancelsTheRunningMarketFetch() {
        var notFound = new TickerNotFoundException("NOPE");
        java.util.concurrent.CountDownLatch marketStarted = new java.util.concurrent.CountDownLatch(1);
        when(fundamentals.analyze("NOPE")).thenAnswer(inv -> {
            marketStarted.await(); // fail only once the market fetch is really running
            throw notFound;
        });
        when(market.overview()).thenAnswer(inv -> {
            marketStarted.countDown();
            Thread.sleep(60_000); // like waiting for the 12 s throttle six times; an interrupt ends it
            return AnalysisTestData.market();
        });

        long start = System.nanoTime();
        assertThatThrownBy(() -> service.analyze("NOPE")).isSameAs(notFound);
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - start)).isLessThan(java.time.Duration.ofSeconds(5));
    }

    @Test
    void llmFailurePropagates() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());
        when(market.overview()).thenReturn(AnalysisTestData.market());

        assertThatThrownBy(() -> service.analyze("AAPL")).isInstanceOf(LlmException.class);
        verify(history, never()).record(any(), any());
    }

    @Test
    void everyGeneratedAnalysisIsRecordedWithItsTrigger() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());
        when(market.overview()).thenReturn(AnalysisTestData.completeMarket());
        llm.answers.add(AnalysisTestData.narrative(Recommendation.HOLD, ""));

        Analysis onDemand = service.analyze("AAPL");
        service.refresh("AAPL");
        Analysis scheduled = service.analyzeScheduled("AAPL");

        // same data, same fixed clock: the three analyses are equal records, so count by trigger
        verify(history, times(2)).record(onDemand, AnalysisTrigger.ON_DEMAND);
        verify(history).record(scheduled, AnalysisTrigger.SCHEDULED);
    }

    @Test
    void scheduledAnalysisIsNotRateLimited() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());
        when(market.overview()).thenReturn(AnalysisTestData.completeMarket());
        llm.answers.add(AnalysisTestData.narrative(Recommendation.HOLD, ""));
        service.refresh("AAPL"); // the one permit of this test's limiter

        assertThat(service.analyzeScheduled("AAPL")).isNotNull();
        assertThat(service.analyzeScheduled("AAPL")).isNotNull();
    }

    @Test
    void failedAnalysisIsNotRecorded() {
        when(fundamentals.analyze("NOPE")).thenThrow(new TickerNotFoundException("NOPE"));
        when(market.overview()).thenReturn(AnalysisTestData.market());

        assertThatThrownBy(() -> service.analyzeScheduled("NOPE")).isInstanceOf(TickerNotFoundException.class);
        verify(history, never()).record(any(), any());
    }
}
