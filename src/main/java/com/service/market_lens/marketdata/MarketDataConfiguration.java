package com.service.market_lens.marketdata;

import com.service.market_lens.cache.CacheSpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.ParameterizedTypeReference;

import java.util.List;

/**
 * Vendor-neutral wiring of the market-data port: the cached {@link MarketDataProvider} everyone injects, on top of
 * whichever {@link VendorAdapter} is active, and the caches it uses.
 */
@Configuration(proxyBeanMethods = false)
class MarketDataConfiguration {

    @Bean
    @Primary
    MarketDataProvider cachingMarketDataProvider(@VendorAdapter MarketDataProvider vendor) {
        return new CachingMarketDataProvider(vendor);
    }

    @Bean
    CacheSpec fundamentalsCache() {
        return new CacheSpec(CachingMarketDataProvider.FUNDAMENTALS, CompanyFundamentals.class);
    }

    @Bean
    CacheSpec earningsCache() {
        return new CacheSpec(CachingMarketDataProvider.EARNINGS,
                new ParameterizedTypeReference<List<EarningsReport>>() { }.getType());
    }

    @Bean
    CacheSpec indicesCache() {
        return new CacheSpec(CachingMarketDataProvider.INDICES,
                new ParameterizedTypeReference<List<IndexSnapshot>>() { }.getType());
    }
}
