package com.service.market_lens.cache;

import com.service.market_lens.TestDatabase;
import com.service.market_lens.analysis.Analysis;
import com.service.market_lens.analysis.AnalysisTestData;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every real cache (as the app declares it, with Boot's {@code JsonMapper}) writes its values as JSON and reads back an
 * equal value. Records with nullable fields, {@code BigDecimal}s and nested lists all have to survive the round trip,
 * or every cache hit would fail. No Redis needed: the serializers are tested directly.
 */
@SpringBootTest
@Import(TestDatabase.class)
@Testcontainers(disabledWithoutDocker = true)
class CacheSerializationIT {

    /** One realistic value per cache. A new cache must be added here, see {@link #everyCacheHasASample}. */
    private static final Map<String, Object> SAMPLES = Map.of(
            "fundamentals", AlphaVantageFixtures.fundamentals("AAPL"),
            "earnings", AlphaVantageFixtures.earnings("AAPL", 8),
            "indices", List.of(AlphaVantageFixtures.indexSnapshot("SPY")),
            "analysis", new Analysis(AnalysisTestData.apple(), AnalysisTestData.completeMarket(),
                    AnalysisTestData.narrative(Recommendation.BUY, "EPS beat and 11.72% growth"),
                    Instant.parse("2026-12-11T10:00:00Z")));

    @Autowired
    RedisCacheManager cacheManager;

    @Autowired
    List<CacheSpec> specs;

    @Test
    void everyCacheHasASample() {
        assertThat(SAMPLES.keySet())
                .containsExactlyInAnyOrderElementsOf(specs.stream().map(CacheSpec::name).toList())
                .containsExactlyInAnyOrderElementsOf(cacheManager.getCacheConfigurations().keySet());
    }

    @Test
    void everyCacheValueSurvivesTheRoundTrip() {
        cacheManager.getCacheConfigurations().forEach((name, config) -> {
            var pair = config.getValueSerializationPair();
            Object value = SAMPLES.get(name);

            ByteBuffer json = pair.write(value);
            Object back = pair.read(json);

            assertThat(back).as(name).isEqualTo(value);
        });
    }

    @Test
    void analysisCacheKeepsTheDegradationFlags() {
        var config = cacheManager.getCacheConfigurations().get("analysis");
        var degraded = new Analysis(AnalysisTestData.apple(), null,
                AnalysisTestData.narrative(Recommendation.HOLD, ""), Instant.parse("2026-12-11T10:00:00Z"));

        var back = (Analysis) config.getValueSerializationPair().read(config.getValueSerializationPair().write(degraded));

        assertThat(back.market()).isNull();
        assertThat(back.fundamentals().earningsUnavailable()).isFalse();
        assertThat(back).isEqualTo(degraded);
    }
}
