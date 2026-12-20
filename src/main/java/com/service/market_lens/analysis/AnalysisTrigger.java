package com.service.market_lens.analysis;

/** What caused an analysis to be generated; stored with every {@link AnalysisRecord}. */
public enum AnalysisTrigger {

    /** A client asked: {@code GET /api/v1/analysis/{ticker}} on a cache miss, or with {@code refresh=true}. */
    ON_DEMAND,

    /** The watchlist schedule ({@code marketlens.watchlist.schedule}). */
    SCHEDULED
}
