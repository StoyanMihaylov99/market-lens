package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Recommendation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * What the LLM writes: interpretation only. Every number in the response comes from code; this record carries text
 * and the (possibly one-step-adjusted) recommendation. Its JSON schema is sent to the model as structured output.
 * Sizes are checked after parsing (Bean Validation), not in the schema; violations are fed back to the model.
 *
 * @param recommendation  the rule-based recommendation, or one step away from it (BUY↔HOLD↔SELL), see
 *                        {@link RecommendationGuard}
 * @param deviationReason why the recommendation differs from the rule-based one; empty when it does not
 * @param bullishFactors  short phrases supporting the stock, from the given data
 * @param bearishFactors  short phrases against it
 * @param risks           what could go wrong
 * @param marketContext   one sentence on the broad market
 * @param summary         a short neutral paragraph
 */
public record AnalysisNarrative(
        @NotNull Recommendation recommendation,
        @NotNull @Size(max = 400) String deviationReason,
        @NotNull @Size(max = 5) List<@NotBlank @Size(max = 200) String> bullishFactors,
        @NotNull @Size(max = 5) List<@NotBlank @Size(max = 200) String> bearishFactors,
        @NotNull @Size(min = 1, max = 5) List<@NotBlank @Size(max = 200) String> risks,
        @NotBlank @Size(max = 400) String marketContext,
        @NotBlank @Size(max = 1500) String summary) {

    public AnalysisNarrative {
        bullishFactors = bullishFactors == null ? null : List.copyOf(bullishFactors);
        bearishFactors = bearishFactors == null ? null : List.copyOf(bearishFactors);
        risks = risks == null ? null : List.copyOf(risks);
    }
}
