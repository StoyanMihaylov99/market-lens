package com.service.market_lens.metrics;

/**
 * Direction of an index, or of the broad market, from the price's position against its moving averages
 * ({@link MarketContextEngine}).
 */
public enum Trend {
    /** Price clearly above every available moving average. */
    UPTREND,
    /** Price clearly below every available moving average. */
    DOWNTREND,
    /** Anything in between: near an average, or above one and below another. Also the overall label for mixed signals. */
    SIDEWAYS
}
