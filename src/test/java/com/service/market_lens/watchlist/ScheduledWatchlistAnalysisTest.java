package com.service.market_lens.watchlist;

import com.service.market_lens.ai.LlmException;
import com.service.market_lens.analysis.AnalysisService;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The scheduled run with the analysis mocked and a fixed clock: order, failures and the provider's rate limit. */
@ExtendWith(OutputCaptureExtension.class)
class ScheduledWatchlistAnalysisTest {

    private final WatchlistService watchlists = mock(WatchlistService.class);
    private final AnalysisService analysis = mock(AnalysisService.class);
    private final ScheduledWatchlistAnalysis job = new ScheduledWatchlistAnalysis(watchlists, analysis,
            Clock.fixed(Instant.parse("2026-12-18T22:30:00Z"), ZoneOffset.UTC));

    @Test
    void analysesEveryWatchedTickerOnceInOrder() {
        when(watchlists.watchedTickers()).thenReturn(List.of("AAPL", "MSFT", "PLUG"));

        assertThat(job.run()).isEqualTo(new ScheduledWatchlistAnalysis.Result(3, 0, 0));

        var order = inOrder(analysis);
        order.verify(analysis).analyzeScheduled("AAPL");
        order.verify(analysis).analyzeScheduled("MSFT");
        order.verify(analysis).analyzeScheduled("PLUG");
        order.verifyNoMoreInteractions();
    }

    @Test
    void aFailedTickerIsSkippedAndTheRunGoesOn(CapturedOutput output) {
        when(watchlists.watchedTickers()).thenReturn(List.of("AAPL", "XYZQ", "MSFT", "PLUG"));
        when(analysis.analyzeScheduled("XYZQ")).thenThrow(new TickerNotFoundException("XYZQ"));
        when(analysis.analyzeScheduled("MSFT")).thenThrow(new LlmException("invalid output", null));

        assertThat(job.run()).isEqualTo(new ScheduledWatchlistAnalysis.Result(2, 2, 0));

        verify(analysis).analyzeScheduled("PLUG");
        assertThat(output).contains("Scheduled analysis of XYZQ failed", "Scheduled analysis of MSFT failed",
                "Scheduled analysis done in 0s: 2 analysed, 2 failed, 0 skipped");
    }

    @Test
    void theProviderRateLimitStopsTheRun(CapturedOutput output) {
        when(watchlists.watchedTickers()).thenReturn(List.of("AAPL", "MSFT", "PLUG", "TSLA"));
        when(analysis.analyzeScheduled("MSFT")).thenThrow(new ProviderRateLimitedException("alphavantage", null));

        assertThat(job.run()).isEqualTo(new ScheduledWatchlistAnalysis.Result(1, 1, 2));

        verify(analysis, never()).analyzeScheduled("PLUG");
        verify(analysis, never()).analyzeScheduled("TSLA");
        assertThat(output).contains("stopped at MSFT: market data rate limit reached, 2 tickers not analysed");
    }

    @Test
    void nothingToDoWithoutWatchedTickers() {
        when(watchlists.watchedTickers()).thenReturn(List.of());

        assertThat(job.run()).isEqualTo(new ScheduledWatchlistAnalysis.Result(0, 0, 0));
        verify(analysis, never()).analyzeScheduled(anyString());
    }
}
