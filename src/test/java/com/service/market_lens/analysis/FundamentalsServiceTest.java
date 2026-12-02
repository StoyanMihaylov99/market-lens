package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.analysis.scoring.ScoringTestData;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.EarningsReport;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.metrics.SurpriseOutcome;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Orchestration only: provider mocked, real metrics and scoring. */
class FundamentalsServiceTest {

    private final MarketDataProvider provider = mock(MarketDataProvider.class);
    private final FundamentalsService service =
            new FundamentalsService(provider, ScoringTestData.engine(), ScoringTestData.EARNINGS);

    @Test
    void computesMetricsAndScoreFromProviderData() {
        when(provider.getFundamentals("AAPL")).thenReturn(AlphaVantageFixtures.fundamentals("AAPL"));
        when(provider.getRecentEarnings("AAPL", FundamentalsService.EARNINGS_HISTORY))
                .thenReturn(AlphaVantageFixtures.earnings("AAPL", FundamentalsService.EARNINGS_HISTORY));

        FundamentalsAnalysis analysis = service.analyze("AAPL");

        assertThat(analysis.ticker()).isEqualTo("AAPL");
        assertThat(analysis.metrics().priceToEarnings()).isEqualByComparingTo("38.6537");
        assertThat(analysis.metrics().epsSurprise()).isEqualByComparingTo("0.0354");
        assertThat(analysis.earnings().epsOutcome()).isEqualTo(SurpriseOutcome.BEAT);
        assertThat(analysis.earnings().latest().periodEnd()).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(analysis.score().value()).isEqualTo(63);
        assertThat(analysis.score().recommendation()).isEqualTo(Recommendation.HOLD);
        assertThat(analysis.dataAsOf()).isEqualTo(AlphaVantageFixtures.FETCHED_AT);
    }

    @Test
    void providerFailuresPropagateUnchanged() {
        var failure = new ProviderUnavailableException("test", "down", null);
        when(provider.getFundamentals("AAPL")).thenThrow(failure);

        assertThatThrownBy(() -> service.analyze("AAPL")).isSameAs(failure);
    }

    @Test
    void unknownTickerFailsBeforeSpendingEarningsCalls() {
        when(provider.getFundamentals("NOPE")).thenThrow(new TickerNotFoundException("NOPE"));

        assertThatThrownBy(() -> service.analyze("NOPE")).isInstanceOf(TickerNotFoundException.class);
        verify(provider, never()).getRecentEarnings(anyString(), anyInt());
    }

    @Test
    void earningsOutageDoesNotDiscardFundamentals() {
        when(provider.getFundamentals("AAPL")).thenReturn(AlphaVantageFixtures.fundamentals("AAPL"));
        when(provider.getRecentEarnings("AAPL", FundamentalsService.EARNINGS_HISTORY))
                .thenThrow(new ProviderRateLimitedException("test", null));

        FundamentalsAnalysis analysis = service.analyze("AAPL");

        assertThat(analysis.metrics().priceToEarnings()).isEqualByComparingTo("38.6537");
        assertThat(analysis.earnings().latest()).isNull();
        assertThat(analysis.score().rules()).filteredOn(r -> !r.applied()).extracting(r -> r.rule())
                .containsExactly("eps-surprise");
        // 5 of 6 rules: 31 / 50 = 62, confidence stays HIGH (0.8333)
        assertThat(analysis.score().value()).isEqualTo(62);
    }

    @Test
    void earningsProviderUnavailableAlsoDegradesGracefully() {
        when(provider.getFundamentals("AAPL")).thenReturn(AlphaVantageFixtures.fundamentals("AAPL"));
        when(provider.getRecentEarnings("AAPL", FundamentalsService.EARNINGS_HISTORY))
                .thenThrow(new ProviderUnavailableException("test", "down", null));

        assertThat(service.analyze("AAPL").earnings().epsOutcome()).isEqualTo(SurpriseOutcome.UNKNOWN);
    }

    @Test
    void unknownTickerFromEarningsIsNotHidden() {
        when(provider.getFundamentals("AAPL")).thenReturn(AlphaVantageFixtures.fundamentals("AAPL"));
        when(provider.getRecentEarnings("AAPL", FundamentalsService.EARNINGS_HISTORY))
                .thenThrow(new TickerNotFoundException("AAPL"));

        assertThatThrownBy(() -> service.analyze("AAPL")).isInstanceOf(TickerNotFoundException.class);
    }

    @Test
    void releaseNewerThanTheStatementsIsLeftOutOfComparisonAndScore() {
        // EARNINGS already lists Q4 (2026-12-31), INCOME_STATEMENT still ends at Q3 (2026-09-30)
        List<EarningsReport> withNewRelease = new java.util.ArrayList<>();
        withNewRelease.add(new EarningsReport("AAPL", LocalDate.of(2027, 1, 29), LocalDate.of(2026, 12, 31),
                2027, null, new BigDecimal("9.99"), new BigDecimal("2.00"), null, null, null));
        withNewRelease.addAll(AlphaVantageFixtures.earnings("AAPL", 7));
        when(provider.getFundamentals("AAPL")).thenReturn(AlphaVantageFixtures.fundamentals("AAPL"));
        when(provider.getRecentEarnings("AAPL", FundamentalsService.EARNINGS_HISTORY)).thenReturn(withNewRelease);

        FundamentalsAnalysis analysis = service.analyze("AAPL");

        assertThat(analysis.earnings().latest().periodEnd()).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(analysis.earnings().revenueGrowthQoQ()).isEqualByComparingTo("0.0462");
        assertThat(analysis.metrics().epsSurprise()).isEqualByComparingTo("0.0354");
        assertThat(analysis.score().value()).isEqualTo(63);
    }

    @Test
    void companyWithoutEarningsHistoryStillGetsAnAnalysis() {
        when(provider.getFundamentals("AAPL")).thenReturn(AlphaVantageFixtures.fundamentals("AAPL"));
        when(provider.getRecentEarnings("AAPL", FundamentalsService.EARNINGS_HISTORY)).thenReturn(List.of());

        FundamentalsAnalysis analysis = service.analyze("AAPL");

        assertThat(analysis.earnings().latest()).isNull();
        assertThat(analysis.earnings().epsOutcome()).isEqualTo(SurpriseOutcome.UNKNOWN);
        assertThat(analysis.metrics().epsSurprise()).isNull();
        assertThat(analysis.score().rules()).filteredOn(r -> !r.applied()).extracting(r -> r.rule())
                .containsExactly("eps-surprise");
    }
}
