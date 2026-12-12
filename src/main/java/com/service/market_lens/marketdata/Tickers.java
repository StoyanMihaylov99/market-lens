package com.service.market_lens.marketdata;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The ticker format every edge (REST API, MCP tools) accepts before calling a {@link MarketDataProvider}. Checking it
 * there keeps malformed input from costing a provider request.
 */
public final class Tickers {

    /**
     * Letters, digits, dot and dash, 1–12 characters, starting with a letter or digit: {@code AAPL}, {@code BRK.B},
     * {@code 0700.HK}, {@code RDS-A}. Lower case is accepted and normalised. Punctuation-only input ({@code ---})
     * is rejected. A compile-time constant, so it can be used in {@code @Pattern}.
     */
    public static final String PATTERN = "[A-Za-z0-9][A-Za-z0-9.\\-]{0,11}";

    private static final Pattern COMPILED = Pattern.compile(PATTERN);

    private Tickers() {
    }

    public static boolean isValid(@Nullable String ticker) {
        return ticker != null && COMPILED.matcher(ticker).matches();
    }

    /** Upper-cases a ticker; providers expect the normalised form. Validate first with {@link #isValid}. */
    public static String normalize(String ticker) {
        return ticker.toUpperCase(Locale.ROOT);
    }
}
