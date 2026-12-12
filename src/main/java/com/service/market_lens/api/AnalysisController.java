package com.service.market_lens.api;

import com.service.market_lens.analysis.AnalysisService;
import com.service.market_lens.marketdata.Tickers;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Full analysis endpoint. Lives in {@code api/} while the API is small (CONTEXT.md, package rule 1). */
@RestController
@RequestMapping("/api/v1/analysis")
class AnalysisController {

    private final AnalysisService analysisService;

    AnalysisController(AnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    /**
     * Metrics, score and market context from code, interpretation from the LLM. Served from the cache when a complete
     * analysis of the ticker is there (TTL {@code CACHE_TTL_MINUTES}); otherwise built, which costs the provider calls
     * not already cached plus one or more LLM calls.
     *
     * @param refresh {@code true} = build a new analysis even if one is cached (a new LLM call on the cached provider
     *                data); rate-limited, 429 when used too often
     */
    @GetMapping("/{ticker}")
    AnalysisResponse analysis(@PathVariable @Pattern(regexp = Tickers.PATTERN) String ticker,
                              @RequestParam(defaultValue = "false") boolean refresh) {
        String normalized = Tickers.normalize(ticker);
        return AnalysisResponse.from(refresh ? analysisService.refresh(normalized) : analysisService.analyze(normalized));
    }
}
