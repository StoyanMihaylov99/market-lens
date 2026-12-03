package com.service.market_lens.ai;

import java.util.List;
import java.util.function.Function;

/**
 * The one entry point other features use to get typed output from the LLM (CONTEXT.md: features depend on
 * {@code ai} only through a small interface, so it can move to its own module later).
 */
public interface StructuredOutputClient {

    /**
     * Asks the model for one {@code type} instance. The output is parsed, checked with Bean Validation and then with
     * {@code rules}; on failure the call is repeated with the problems as feedback, up to
     * {@code marketlens.ai.max-attempts} times.
     *
     * @param systemPrompt role and rules
     * @param userPrompt   the data and the task
     * @param type         a record; its JSON schema is sent to the model (native structured output)
     * @param rules        extra checks the type cannot express; returns human-readable problems, empty = valid
     * @throws LlmException if the provider fails or no attempt produced valid output
     */
    <T> T generate(String systemPrompt, String userPrompt, Class<T> type, Function<T, List<String>> rules);
}
