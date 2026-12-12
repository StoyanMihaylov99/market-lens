package com.service.market_lens;

import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.VendorAdapter;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * Full-application tests without Alpha Vantage: a Mockito mock takes the adapter's place as the {@link VendorAdapter},
 * under the real caching layer. Use with these properties (annotations can't share an array constant):
 * <pre>
 * marketlens.market-data.provider=stub                       # turns the real adapter off
 * marketlens.market-context.indices[0].symbol=SPY            # the only index with a recorded fixture
 * marketlens.market-context.indices[0].name=S&amp;P 500 (SPY)
 * </pre>
 */
@TestConfiguration(proxyBeanMethods = false)
public class StubMarketData {

    @Bean
    @VendorAdapter
    MarketDataProvider stubVendor() {
        return mock(MarketDataProvider.class);
    }

    /** Resets the mock (contexts are shared between test classes) and answers AAPL and SPY from the fixtures. */
    public static void answerFromFixtures(MarketDataProvider vendor) {
        reset(vendor);
        when(vendor.getFundamentals("AAPL")).thenReturn(AlphaVantageFixtures.fundamentals("AAPL"));
        when(vendor.getRecentEarnings("AAPL", 8)).thenReturn(AlphaVantageFixtures.earnings("AAPL", 8));
        when(vendor.getIndices(List.of("SPY"))).thenReturn(List.of(AlphaVantageFixtures.indexSnapshot("SPY")));
    }
}
