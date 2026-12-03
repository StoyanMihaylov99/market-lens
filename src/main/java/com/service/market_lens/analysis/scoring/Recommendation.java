package com.service.market_lens.analysis.scoring;

/**
 * Direction of the view on a stock. Not financial advice.
 * <p>
 * {@link #BUY}, {@link #HOLD} and {@link #SELL} form a ladder (an LLM may move one step along it, Phase 5).
 * {@link #INSUFFICIENT_DATA} is not on the ladder: it means "no view", not "neutral" (decision D7, 2026-12-03).
 */
public enum Recommendation {
    BUY,
    HOLD,
    SELL,
    /**
     * Too few scoring rules could run ({@link Confidence#LOW}) for any view. Not SELL: missing data is mostly a
     * vendor or listing gap, not a weakness of the company. Not HOLD: that would read as "balanced evidence".
     */
    INSUFFICIENT_DATA
}
