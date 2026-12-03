package com.service.market_lens.analysis;

import com.service.market_lens.marketdata.DailyClose;
import com.service.market_lens.marketdata.IndexSnapshot;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import com.service.market_lens.metrics.MarketContext;
import com.service.market_lens.metrics.MarketThresholds;
import com.service.market_lens.metrics.Trend;
import com.service.market_lens.metrics.VolatilityLevel;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Orchestration only: provider mocked, real engine. */
class MarketContextServiceTest {

    private static final MarketThresholds THRESHOLDS =
            new MarketThresholds(new BigDecimal("0.01"), 20, new BigDecimal("0.15"), new BigDecimal("0.25"));

    private final MarketDataProvider provider = mock(MarketDataProvider.class);
    private final MarketContextService service = new MarketContextService(provider, properties(), THRESHOLDS);

    private static MarketContextProperties properties() {
        return new MarketContextProperties(List.of(
                new MarketContextProperties.Index("SPY", "S&P 500 (SPY)"),
                new MarketContextProperties.Index("QQQ", "Nasdaq-100 (QQQ)"),
                new MarketContextProperties.Index("DIA", null)),
                new BigDecimal("0.01"),
                new MarketContextProperties.Volatility(20, new BigDecimal("0.15"), new BigDecimal("0.25")));
    }

    /** Price 110, averages 100 → UPTREND; too little history for volatility. */
    private static IndexSnapshot rising(String symbol) {
        return new IndexSnapshot(symbol, null, new BigDecimal("110"), null, new BigDecimal("100"),
                new BigDecimal("100"), List.of(new DailyClose(LocalDate.of(2026, 11, 18), new BigDecimal("110"))));
    }

    @Test
    void allIndicesAvailable() {
        when(provider.getIndices(List.of("SPY"))).thenReturn(List.of(AlphaVantageFixtures.indexSnapshot("SPY")));
        when(provider.getIndices(List.of("QQQ"))).thenReturn(List.of(rising("QQQ")));
        when(provider.getIndices(List.of("DIA"))).thenReturn(List.of(rising("DIA")));

        MarketContext context = service.overview();

        assertThat(context.indices()).extracting("symbol").containsExactly("SPY", "QQQ", "DIA");
        assertThat(context.indices()).extracting("name").containsExactly("S&P 500 (SPY)", "Nasdaq-100 (QQQ)", null);
        assertThat(context.unavailable()).isEmpty();
        assertThat(context.overallTrend()).isEqualTo(Trend.UPTREND); // SPY down, QQQ and DIA up
        assertThat(context.overallVolatility()).isEqualTo(VolatilityLevel.MODERATE); // only SPY has enough history
        assertThat(context.asOf()).isEqualTo(LocalDate.of(2026, 11, 19));
    }

    @Test
    void missingIndexGivesPartialContext() {
        when(provider.getIndices(List.of("SPY"))).thenReturn(List.of(AlphaVantageFixtures.indexSnapshot("SPY")));
        when(provider.getIndices(List.of("QQQ"))).thenThrow(new ProviderUnavailableException("test", "down", null));
        when(provider.getIndices(List.of("DIA"))).thenThrow(new TickerNotFoundException("DIA"));

        MarketContext context = service.overview();

        assertThat(context.indices()).extracting("symbol").containsExactly("SPY");
        assertThat(context.unavailable()).containsExactly("QQQ", "DIA");
        assertThat(context.overallTrend()).isEqualTo(Trend.DOWNTREND);
        assertThat(context.description()).endsWith("No data for QQQ, DIA.");
    }

    @Test
    void stopsCallingAfterRateLimit() {
        when(provider.getIndices(List.of("SPY"))).thenReturn(List.of(AlphaVantageFixtures.indexSnapshot("SPY")));
        when(provider.getIndices(List.of("QQQ"))).thenThrow(new ProviderRateLimitedException("test", null));

        MarketContext context = service.overview();

        assertThat(context.unavailable()).containsExactly("QQQ", "DIA");
        verify(provider, never()).getIndices(List.of("DIA"));
    }

    @Test
    void nothingAvailableBecauseOfRateLimitRethrowsIt() {
        var rateLimited = new ProviderRateLimitedException("test", Duration.ofSeconds(30));
        when(provider.getIndices(List.of("SPY"))).thenThrow(new ProviderUnavailableException("test", "down", null));
        when(provider.getIndices(List.of("QQQ"))).thenThrow(rateLimited);

        assertThatThrownBy(service::overview).isSameAs(rateLimited); // preferred: it carries Retry-After
        verify(provider, never()).getIndices(List.of("DIA"));
    }

    @Test
    void nothingAvailableBecauseOfOutageRethrowsFirstFailure() {
        var outage = new ProviderUnavailableException("test", "down", null);
        when(provider.getIndices(List.of("SPY"))).thenThrow(outage);
        when(provider.getIndices(List.of("QQQ"))).thenThrow(new TickerNotFoundException("QQQ"));
        when(provider.getIndices(List.of("DIA"))).thenThrow(new ProviderUnavailableException("test", "again", null));

        assertThatThrownBy(service::overview).isSameAs(outage);
    }

    @Test
    void noDataForAnyIndexIsUnavailableNotNotFound() {
        when(provider.getIndices(List.of("SPY"))).thenThrow(new TickerNotFoundException("SPY"));
        when(provider.getIndices(List.of("QQQ"))).thenThrow(new TickerNotFoundException("QQQ"));
        when(provider.getIndices(List.of("DIA"))).thenThrow(new TickerNotFoundException("DIA"));

        assertThatThrownBy(service::overview)
                .isInstanceOf(ProviderUnavailableException.class) // 503, retryable; not 404 or 500
                .hasMessageContaining("[SPY, QQQ, DIA]");
    }
}
