package com.service.market_lens.analysis;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * "The LLM never does the math", checked: every number in the narrative must appear in the prompt it was given.
 * An invented threshold ("below 15%") or a recomputed figure is rejected and sent back as feedback.
 * <p>
 * Deliberately simple: numbers are compared as written, ignoring sign, a trailing % and thousands separators, so
 * "+11.72%" in the data allows "11.72%" in the text. Rounded variants ("11.7%") count as new numbers. Plain integers up
 * to 10 are allowed ("two of six rules", "Q4"), since they are counts rather than figures.
 */
final class NumberGuard {

    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,]*(?:\\.\\d+)?");
    private static final int SMALL_COUNT = 10;

    private NumberGuard() {
    }

    /** @return problems for the model; empty when every number is taken from {@code prompt} */
    static List<String> check(AnalysisNarrative narrative, String prompt) {
        Set<String> known = numbers(prompt);
        Set<String> unknown = new LinkedHashSet<>();
        texts(narrative).forEach(text -> {
            for (String n : numbers(text)) {
                if (!known.contains(n) && !isSmallCount(n)) {
                    unknown.add(n);
                }
            }
        });
        List<String> problems = new ArrayList<>();
        if (!unknown.isEmpty()) {
            problems.add("these numbers do not appear in the data: " + String.join(", ", unknown)
                    + ". Use only numbers copied exactly from the data, or describe without numbers");
        }
        return problems;
    }

    private static Stream<String> texts(AnalysisNarrative n) {
        return Stream.of(
                        Stream.of(n.deviationReason(), n.marketContext(), n.summary()),
                        n.bullishFactors() == null ? Stream.<String>empty() : n.bullishFactors().stream(),
                        n.bearishFactors() == null ? Stream.<String>empty() : n.bearishFactors().stream(),
                        n.risks() == null ? Stream.<String>empty() : n.risks().stream())
                .flatMap(s -> s)
                .filter(s -> s != null && !s.isBlank());
    }

    static Set<String> numbers(String text) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            String n = m.group().replace(",", "");
            found.add(n.endsWith(".") ? n.substring(0, n.length() - 1) : n);
        }
        return found;
    }

    private static boolean isSmallCount(String n) {
        return !n.contains(".") && n.length() <= 2 && Integer.parseInt(n) <= SMALL_COUNT;
    }
}
