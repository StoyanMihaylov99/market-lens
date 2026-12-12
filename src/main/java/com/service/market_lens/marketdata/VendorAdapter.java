package com.service.market_lens.marketdata;

import org.springframework.beans.factory.annotation.Qualifier;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the vendor adapter's {@link MarketDataProvider} bean (e.g. Alpha Vantage). Only the caching layer injects it;
 * every other component injects plain {@code MarketDataProvider} and gets the cached one (the {@code @Primary} bean in
 * {@link MarketDataConfiguration}), so no caller can bypass the cache by accident.
 * <p>
 * Every vendor configuration must put this on its provider bean; without it the app fails at startup.
 */
@Target({ElementType.METHOD, ElementType.TYPE, ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Qualifier
public @interface VendorAdapter {
}
