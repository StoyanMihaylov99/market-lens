package com.service.market_lens.marketdata;

import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The caching rules of {@link CachingMarketDataProvider} — keys, what is cached, what is not — on Spring's real caching
 * proxy with an in-memory cache manager. Redis itself is covered by {@code CachingIT}.
 */
@SpringJUnitConfig
class CachingMarketDataProviderTest {

    @Configuration
    @EnableCaching
    static class Config {
        @Bean
        @VendorAdapter
        MarketDataProvider vendor() {
            return mock(MarketDataProvider.class);
        }

        @Bean
        MarketDataProvider cached(@VendorAdapter MarketDataProvider vendor) {
            return new MarketDataConfiguration().cachingMarketDataProvider(vendor);
        }

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(CachingMarketDataProvider.FUNDAMENTALS,
                    CachingMarketDataProvider.EARNINGS, CachingMarketDataProvider.INDICES);
        }
    }

    @Autowired
    @VendorAdapter
    MarketDataProvider vendor;

    @Autowired
    MarketDataProvider cached;

    @Autowired
    CacheManager cacheManager;

    @BeforeEach
    void clear() {
        reset(vendor);
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    @Test
    void fundamentalsAreFetchedOncePerTicker() {
        var apple = AlphaVantageFixtures.fundamentals("AAPL");
        when(vendor.getFundamentals("AAPL")).thenReturn(apple);

        assertThat(cached.getFundamentals("AAPL")).isSameAs(apple);
        assertThat(cached.getFundamentals("AAPL")).isSameAs(apple);

        verify(vendor, times(1)).getFundamentals("AAPL");
        assertThat(cacheManager.getCache(CachingMarketDataProvider.FUNDAMENTALS).get("AAPL")).isNotNull();
    }

    @Test
    void earningsAreKeyedByTickerAndCount() {
        when(vendor.getRecentEarnings("AAPL", 8)).thenReturn(AlphaVantageFixtures.earnings("AAPL", 8));
        when(vendor.getRecentEarnings("AAPL", 2)).thenReturn(AlphaVantageFixtures.earnings("AAPL", 2));

        cached.getRecentEarnings("AAPL", 8);
        cached.getRecentEarnings("AAPL", 8);
        cached.getRecentEarnings("AAPL", 2);

        verify(vendor, times(1)).getRecentEarnings("AAPL", 8);
        verify(vendor, times(1)).getRecentEarnings("AAPL", 2);
        assertThat(cacheManager.getCache(CachingMarketDataProvider.EARNINGS).get("AAPL:8")).isNotNull();
    }

    @Test
    void indicesAreKeyedBySymbol() {
        when(vendor.getIndices(List.of("SPY"))).thenReturn(List.of(AlphaVantageFixtures.indexSnapshot("SPY")));

        cached.getIndices(List.of("SPY"));
        cached.getIndices(List.of("SPY"));

        verify(vendor, times(1)).getIndices(List.of("SPY"));
        assertThat(cacheManager.getCache(CachingMarketDataProvider.INDICES).get("SPY")).isNotNull();
    }

    @Test
    void failuresAreNeverCached() {
        when(vendor.getFundamentals("AAPL"))
                .thenThrow(new ProviderUnavailableException("test", "HTTP 503", null))
                .thenReturn(AlphaVantageFixtures.fundamentals("AAPL"));

        assertThatThrownBy(() -> cached.getFundamentals("AAPL")).isInstanceOf(ProviderUnavailableException.class);
        assertThat(cached.getFundamentals("AAPL").profile().ticker()).isEqualTo("AAPL");

        verify(vendor, times(2)).getFundamentals("AAPL");
    }

    @Test
    void unknownTickersAreNotCachedEither() {
        when(vendor.getFundamentals("NOPE")).thenThrow(new TickerNotFoundException("NOPE"));

        assertThatThrownBy(() -> cached.getFundamentals("NOPE")).isInstanceOf(TickerNotFoundException.class);
        assertThatThrownBy(() -> cached.getFundamentals("NOPE")).isInstanceOf(TickerNotFoundException.class);

        verify(vendor, times(2)).getFundamentals("NOPE");
    }
}
