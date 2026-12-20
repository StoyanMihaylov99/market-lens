package com.service.market_lens.analysis;

import org.springframework.data.domain.Limit;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/** Stored analyses. Append-only: no update or delete methods. */
interface AnalysisRecordRepository extends Repository<AnalysisRecordEntity, Long> {

    AnalysisRecordEntity save(AnalysisRecordEntity entity);

    /** Newest first; {@code id} breaks ties between analyses generated in the same instant. */
    List<AnalysisRecordEntity> findByTickerOrderByGeneratedAtDescIdDesc(String ticker, Limit limit);

    Optional<AnalysisRecordEntity> findFirstByTickerOrderByGeneratedAtDescIdDesc(String ticker);
}
