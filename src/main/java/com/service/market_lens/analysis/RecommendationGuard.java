package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Recommendation;

import java.util.ArrayList;
import java.util.List;

/**
 * Enforces in code what the prompt asks: the LLM may move the rule-based recommendation by <b>at most one step</b> on
 * the BUY↔HOLD↔SELL ladder, and must say why. {@link Recommendation#INSUFFICIENT_DATA} is not on the ladder
 * (decision D7): it can neither be left nor produced by the LLM.
 */
final class RecommendationGuard {

    private RecommendationGuard() {
    }

    /** @return problems in a form that can be sent back to the model; empty when the narrative is acceptable */
    static List<String> check(Recommendation base, AnalysisNarrative narrative) {
        List<String> problems = new ArrayList<>();
        Recommendation chosen = narrative.recommendation();
        if (chosen == null) {
            return problems; // reported by Bean Validation
        }
        if (base == Recommendation.INSUFFICIENT_DATA) {
            if (chosen != base) {
                problems.add("recommendation must be INSUFFICIENT_DATA: too few scoring rules had data for any view");
            }
            return problems;
        }
        if (chosen == Recommendation.INSUFFICIENT_DATA) {
            problems.add("recommendation INSUFFICIENT_DATA is reserved for low scoring coverage; choose BUY, HOLD or SELL");
            return problems;
        }
        if (Math.abs(rung(chosen) - rung(base)) > 1) {
            problems.add("recommendation may move at most one step from the rule-based " + base + "; " + chosen
                    + " is two steps away");
        }
        boolean hasReason = narrative.deviationReason() != null && !narrative.deviationReason().isBlank();
        if (chosen != base && !hasReason) {
            problems.add("deviationReason is required when the recommendation differs from the rule-based " + base);
        }
        return problems;
    }

    private static int rung(Recommendation recommendation) {
        return switch (recommendation) {
            case BUY -> 0;
            case HOLD -> 1;
            case SELL -> 2;
            case INSUFFICIENT_DATA -> throw new IllegalArgumentException("not on the ladder");
        };
    }
}
