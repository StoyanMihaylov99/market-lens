package com.service.market_lens.cache;

import io.lettuce.core.ClientOptions;
import org.apache.commons.logging.LogFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Redis-backed caching for {@code @Cacheable} methods. Boot auto-configures the {@code RedisCacheManager} (connection
 * from {@code spring.data.redis.*}); this class adds:
 * <ul>
 *   <li>one cache per {@link CacheSpec} bean, with the TTL from {@code marketlens.cache.ttl} and a JSON serializer for
 *       the spec's value type (Boot's {@code JsonMapper}, so the cached JSON looks like the API's);</li>
 *   <li>no other caches: a {@code @Cacheable} naming an undeclared cache fails loudly instead of silently getting a
 *       default (JDK-serialization) cache that cannot store records;</li>
 *   <li>null results are never cached;</li>
 *   <li>Lettuce rejects commands while disconnected instead of queueing them, so a Redis outage costs no waiting;</li>
 *   <li>a {@link CacheErrorHandler} that logs and carries on: when Redis is down or an entry cannot be read (e.g. written
 *       by an older version), the method simply runs as if the cache were empty. The cache is an optimisation, never a
 *       reason to fail a request.</li>
 * </ul>
 * Exceptions are never cached (Spring's cache abstraction stores return values only), so a provider outage or rate
 * limit is retried on the next request.
 */
@Configuration(proxyBeanMethods = false)
@EnableCaching
class CacheConfiguration implements CachingConfigurer {

    /**
     * WARN without stack trace (when Redis is down, every request logs this), but with the root cause, e.g.
     * {@code Cache 'analysis' failed to get entry with key 'AAPL' (RedisConnectionFailureException: Unable to connect)}.
     */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler(LogFactory.getLog(CacheConfiguration.class), false) {
            @Override
            protected void logCacheError(Supplier<String> messageSupplier, RuntimeException exception) {
                super.logCacheError(() -> messageSupplier.get() + " (" + exception.getClass().getSimpleName() + ": "
                        + NestedExceptionUtils.getMostSpecificCause(exception).getMessage() + ")", exception);
            }
        };
    }

    /**
     * While the connection to Redis is down, Lettuce normally queues commands until it reconnects, so every cache call
     * would wait the full {@code spring.data.redis.timeout}, several times per request. Rejecting them instead makes
     * a cache call fail at once and the request run uncached without delay. Reconnecting stays automatic.
     */
    @Bean
    LettuceClientOptionsBuilderCustomizer failFastWhileRedisIsDisconnected() {
        return options -> options.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }

    @Bean
    RedisCacheManagerBuilderCustomizer typedJsonCaches(List<CacheSpec> specs, CacheProperties properties,
                                                      JsonMapper jsonMapper) {
        Map<String, RedisCacheConfiguration> caches = configurations(specs, properties, jsonMapper);
        return builder -> builder.withInitialCacheConfigurations(caches).disableCreateOnMissingCache();
    }

    /**
     * @throws IllegalStateException at startup when a spec has no TTL, a TTL names no declared cache (a typo would
     *                               otherwise go unnoticed), or two specs share a name
     */
    static Map<String, RedisCacheConfiguration> configurations(List<CacheSpec> specs, CacheProperties properties,
                                                               JsonMapper jsonMapper) {
        Map<String, RedisCacheConfiguration> caches = new LinkedHashMap<>();
        for (CacheSpec spec : specs) {
            Duration ttl = properties.ttl().get(spec.name());
            if (ttl == null) {
                throw new IllegalStateException("No TTL for cache '" + spec.name() + "': set marketlens.cache.ttl."
                        + spec.name());
            }
            var serializer = new JacksonJsonRedisSerializer<>(jsonMapper, jsonMapper.constructType(spec.valueType()));
            var previous = caches.put(spec.name(), RedisCacheConfiguration.defaultCacheConfig()
                    .entryTtl(ttl)
                    .disableCachingNullValues()
                    .serializeValuesWith(SerializationPair.fromSerializer(serializer)));
            if (previous != null) {
                throw new IllegalStateException("Cache '" + spec.name() + "' is declared twice");
            }
        }
        Set<String> unknown = new HashSet<>(properties.ttl().keySet());
        unknown.removeAll(caches.keySet());
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("marketlens.cache.ttl names unknown caches " + unknown
                    + "; declared caches: " + caches.keySet());
        }
        return caches;
    }
}
