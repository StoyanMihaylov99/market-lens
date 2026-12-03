package com.service.market_lens.api;

import com.service.market_lens.analysis.AnalysisService;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

/** Full analysis endpoint. Lives in {@code api/} while the API is small (CONTEXT.md, package rule 1). */
@RestController
@RequestMapping("/api/v1/analysis")
class AnalysisController {

    private final AnalysisService analysisService;

    AnalysisController(AnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    /**
     * Metrics, score and market context from code, interpretation from the LLM. Uncached until Phase 7: one call
     * costs the fundamentals and market overview provider calls plus one or more LLM calls.
     */
    @GetMapping("/{ticker}")
    AnalysisResponse analysis(@PathVariable @Pattern(regexp = Tickers.PATTERN) String ticker) {
        return AnalysisResponse.from(analysisService.analyze(ticker.toUpperCase(Locale.ROOT)));
    }
}
