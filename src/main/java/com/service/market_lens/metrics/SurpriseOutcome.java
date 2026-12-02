package com.service.market_lens.metrics;

/** Actual result versus the analyst estimate. */
public enum SurpriseOutcome {
    /** Surprise above the inline band. */
    BEAT,
    /** Surprise within ± the inline band (inclusive). */
    INLINE,
    /** Surprise below the inline band. */
    MISS,
    /** No estimate (or a zero one), or no actual: the surprise cannot be computed. */
    UNKNOWN
}
