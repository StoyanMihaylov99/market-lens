package com.service.market_lens.metrics;

/** Annualized volatility of daily returns, bucketed by {@link MarketThresholds}. Ordered from calm to turbulent. */
public enum VolatilityLevel {
    LOW,
    MODERATE,
    HIGH
}
