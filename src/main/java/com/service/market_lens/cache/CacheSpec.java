package com.service.market_lens.cache;

import java.lang.reflect.Type;
import java.util.Objects;

/**
 * One cache a feature uses, declared as a bean by that feature: its name (as in {@code @Cacheable(cacheNames = ...)})
 * and the type of the values it stores. The {@code cache} package turns every spec into a Redis cache with a JSON
 * serializer for exactly that type and the TTL from {@code marketlens.cache.ttl.<name>}.
 * <p>
 * The value type is needed because the cached records are final classes: a generic serializer cannot embed type
 * information for them, so each cache reads its JSON back into one known type. For a generic type use
 * {@code new ParameterizedTypeReference<List<X>>() {}.getType()}.
 * <p>
 * Features declare specs so that {@code cache} never depends on them (CONTEXT.md: cross-cutting packages are used by
 * features, never the reverse).
 *
 * @param name      the cache name, also the Redis key prefix ({@code name::key})
 * @param valueType what {@code @Cacheable} methods using this cache return
 */
public record CacheSpec(String name, Type valueType) {

    public CacheSpec {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(valueType, "valueType");
        if (name.isBlank()) {
            throw new IllegalArgumentException("cache name must not be blank");
        }
    }
}
