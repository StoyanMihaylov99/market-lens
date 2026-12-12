package com.service.market_lens.analysis;

import com.service.market_lens.cache.CacheSpec;
import com.service.market_lens.metrics.EarningsThresholds;
import com.service.market_lens.metrics.MarketThresholds;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Spring wiring for the analysis feature. */
@Configuration(proxyBeanMethods = false)
class AnalysisConfiguration {

    /** One instance shared by the earnings comparison and the EPS surprise scoring rule, so "beat" means the same in both. */
    @Bean
    EarningsThresholds earningsThresholds(EarningsProperties properties) {
        return properties.toThresholds();
    }

    /** Fails startup when the thresholds contradict each other (e.g. low volatility above high). */
    @Bean
    MarketThresholds marketThresholds(MarketContextProperties properties) {
        return properties.toThresholds();
    }

    /** Cache for {@link AnalysisService}; TTL {@code marketlens.cache.ttl.analysis} ({@code CACHE_TTL_MINUTES}). */
    @Bean
    CacheSpec analysisCache() {
        return new CacheSpec(AnalysisService.CACHE, Analysis.class);
    }

    /** Time source for {@code generatedAt}; a bean so tests can fix it. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
