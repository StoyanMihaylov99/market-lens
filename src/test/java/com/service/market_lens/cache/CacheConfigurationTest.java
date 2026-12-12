package com.service.market_lens.cache;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Declared caches ↔ configured TTLs, checked at startup so a typo can't silently disable a TTL. */
class CacheConfigurationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static CacheProperties ttl(Map<String, Duration> ttl) {
        return new CacheProperties(ttl);
    }

    @Test
    void everyDeclaredCacheGetsItsTtlAndNoNullValues() {
        var caches = CacheConfiguration.configurations(
                List.of(new CacheSpec("a", String.class), new CacheSpec("b", Integer.class)),
                ttl(Map.of("a", Duration.ofMinutes(5), "b", Duration.ofHours(24))), JSON);

        assertThat(caches).containsOnlyKeys("a", "b");
        assertThat(caches.get("a").getTtlFunction().getTimeToLive("k", "v")).isEqualTo(Duration.ofMinutes(5));
        assertThat(caches.get("b").getTtlFunction().getTimeToLive("k", 1)).isEqualTo(Duration.ofHours(24));
        assertThat(caches.get("a").getAllowCacheNullValues()).isFalse();
    }

    @Test
    void valuesAreStoredAsJsonOfTheDeclaredType() {
        var caches = CacheConfiguration.configurations(List.of(new CacheSpec("a", Sample.class)),
                ttl(Map.of("a", Duration.ofMinutes(5))), JSON);
        var pair = caches.get("a").getValueSerializationPair();

        var bytes = pair.write(new Sample("AAPL", 3));

        assertThat(new String(bytes.array(), bytes.arrayOffset(), bytes.remaining()))
                .isEqualTo("{\"ticker\":\"AAPL\",\"count\":3}");
        assertThat(pair.read(bytes.rewind())).isEqualTo(new Sample("AAPL", 3));
    }

    record Sample(String ticker, int count) {
    }

    @Test
    void redisCommandsFailFastWhileDisconnected() {
        var options = io.lettuce.core.ClientOptions.builder();

        new CacheConfiguration().failFastWhileRedisIsDisconnected().customize(options);

        assertThat(options.build().getDisconnectedBehavior())
                .isEqualTo(io.lettuce.core.ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
        assertThat(options.build().isAutoReconnect()).as("reconnects once Redis is back").isTrue();
    }

    @Test
    void declaredCacheWithoutTtlFailsStartup() {
        assertThatThrownBy(() -> CacheConfiguration.configurations(List.of(new CacheSpec("a", String.class)),
                ttl(Map.of("b", Duration.ofMinutes(5))), JSON))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("marketlens.cache.ttl.a");
    }

    @Test
    void ttlForAnUndeclaredCacheFailsStartup() {
        assertThatThrownBy(() -> CacheConfiguration.configurations(List.of(new CacheSpec("a", String.class)),
                ttl(Map.of("a", Duration.ofMinutes(5), "anaylsis", Duration.ofMinutes(5))), JSON))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("anaylsis");
    }

    @Test
    void cacheDeclaredTwiceFailsStartup() {
        assertThatThrownBy(() -> CacheConfiguration.configurations(
                List.of(new CacheSpec("a", String.class), new CacheSpec("a", Integer.class)),
                ttl(Map.of("a", Duration.ofMinutes(5))), JSON))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("twice");
    }

    @Test
    void specNeedsANameAndAType() {
        assertThatThrownBy(() -> new CacheSpec(" ", String.class)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CacheSpec("a", null)).isInstanceOf(NullPointerException.class);
    }

    // ------------------------------------------------------------------ properties binding

    @Configuration
    @EnableConfigurationProperties(CacheProperties.class)
    static class Props {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Props.class);

    @Test
    void bindsTtlsPerCache() {
        runner.withPropertyValues("marketlens.cache.ttl.fundamentals=24h", "marketlens.cache.ttl.analysis=60m")
                .run(context -> assertThat(context.getBean(CacheProperties.class).ttl())
                        .containsEntry("fundamentals", Duration.ofHours(24))
                        .containsEntry("analysis", Duration.ofMinutes(60)));
    }

    @Test
    void nonPositiveTtlFailsStartup() {
        runner.withPropertyValues("marketlens.cache.ttl.analysis=0m").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("marketlens.cache.ttl.analysis=-1m").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void noTtlsAtAllFailsStartup() {
        runner.run(context -> assertThat(context).hasFailed());
    }
}
