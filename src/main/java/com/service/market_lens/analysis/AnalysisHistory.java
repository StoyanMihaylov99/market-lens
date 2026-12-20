package com.service.market_lens.analysis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * The stored analyses (PostgreSQL, {@code analysis_record}): {@link AnalysisService} records every analysis it
 * generates, the history endpoint and later backtesting read them.
 * <ul>
 *   <li>Recording never fails an analysis: with the database down (or any other failure while recording) the
 *       analysis is still returned and logged as not recorded, like the cache does with Redis down.</li>
 *   <li>One transaction per record: with the database down, the caller waits for one connection timeout, not one
 *       per query.</li>
 *   <li>Change detection: a recommendation that differs from the ticker's previous one is logged at INFO.</li>
 * </ul>
 */
@Service
public class AnalysisHistory {

    /** Most entries one history request returns. */
    public static final int MAX_LIMIT = 365;

    private static final Logger log = LoggerFactory.getLogger(AnalysisHistory.class);

    private final AnalysisRecordRepository repository;
    private final JsonMapper json;
    private final TransactionTemplate transaction;

    AnalysisHistory(AnalysisRecordRepository repository, JsonMapper json, PlatformTransactionManager transactions) {
        this.repository = repository;
        this.json = json;
        this.transaction = new TransactionTemplate(transactions);
    }

    /** Stores the analysis; logs instead of throwing when that fails. */
    void record(Analysis analysis, AnalysisTrigger trigger) {
        String ticker = analysis.fundamentals().ticker();
        try {
            AnalysisRecord record = toRecord(analysis, trigger);
            String metrics = json.writeValueAsString(analysis.fundamentals().metrics());
            transaction.executeWithoutResult(status -> store(record, metrics));
        } catch (DataAccessException | TransactionException e) {
            log.warn("Analysis of {} not recorded in the history: {}", ticker, e.getMessage());
        } catch (RuntimeException e) { // a bug, not an outage: keep the stack trace
            log.error("Analysis of {} not recorded in the history", ticker, e);
        }
    }

    private void store(AnalysisRecord record, String metrics) {
        repository.findFirstByTickerOrderByGeneratedAtDescIdDesc(record.ticker())
                .map(AnalysisRecordEntity::recommendation)
                .filter(previous -> previous != record.recommendation())
                .ifPresent(previous -> log.info("Recommendation for {} changed: {} -> {} ({})",
                        record.ticker(), previous, record.recommendation(), record.trigger()));
        repository.save(new AnalysisRecordEntity(record, metrics));
    }

    /**
     * The ticker's stored analyses, newest first.
     *
     * @param ticker normalised (upper case)
     * @param limit  1 to {@value #MAX_LIMIT}
     */
    public List<AnalysisRecord> recent(String ticker, int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be within 1.." + MAX_LIMIT + ", was " + limit);
        }
        return repository.findByTickerOrderByGeneratedAtDescIdDesc(ticker, Limit.of(limit)).stream()
                .map(AnalysisRecordEntity::toRecord)
                .toList();
    }

    static AnalysisRecord toRecord(Analysis analysis, AnalysisTrigger trigger) {
        FundamentalsAnalysis fundamentals = analysis.fundamentals();
        return new AnalysisRecord(
                fundamentals.ticker(),
                trigger,
                analysis.narrative().recommendation(),
                fundamentals.score().recommendation(),
                analysis.confidence(),
                fundamentals.score().value(),
                fundamentals.score().coverage(),
                fundamentals.metrics().price(),
                analysis.complete(),
                analysis.narrative().summary(),
                fundamentals.dataAsOf(),
                analysis.generatedAt());
    }
}
