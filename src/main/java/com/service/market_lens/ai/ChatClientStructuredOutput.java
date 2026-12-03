package com.service.market_lens.ai;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * {@link StructuredOutputClient} on Spring AI's {@link ChatClient}.
 * <p>
 * The record's JSON schema goes to the model as <b>native structured output</b> (Claude: {@code output_config.format};
 * Ollama: {@code format}), so the reply is JSON of the right shape. Bean Validation and the caller's rules then
 * check the content; a failed check is sent back as feedback on the next attempt.
 * <p>
 * Provider failures (unreachable, bad key, rate limit after the SDK's own retries) are not retried here: another
 * attempt would fail the same way, slower. They become an {@link LlmException} at once.
 */
final class ChatClientStructuredOutput implements StructuredOutputClient {

    private static final Logger log = LoggerFactory.getLogger(ChatClientStructuredOutput.class);

    private final ChatClient chatClient;
    private final StructuredOutputChatOptions defaults;
    private final Validator validator;
    private final int maxAttempts;

    ChatClientStructuredOutput(ChatClient chatClient, StructuredOutputChatOptions defaults, Validator validator,
                               int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1: " + maxAttempts);
        }
        this.chatClient = chatClient;
        this.defaults = defaults;
        this.validator = validator;
        this.maxAttempts = maxAttempts;
    }

    @Override
    public <T> T generate(String systemPrompt, String userPrompt, Class<T> type, Function<T, List<String>> rules) {
        BeanOutputConverter<T> converter = new BeanOutputConverter<>(type);
        String schema = converter.getJsonSchema();
        List<String> problems = List.of();

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            String text = call(systemPrompt, withFeedback(userPrompt, problems), schema);
            T value;
            try {
                value = text == null ? null : converter.convert(text);
            } catch (RuntimeException e) {
                value = null;
            }
            problems = value == null ? List.of("The answer was not valid JSON for the required schema.")
                    : check(value, rules);
            if (problems.isEmpty()) {
                return value;
            }
            log.warn("LLM output rejected (attempt {}/{}): {}", attempt, maxAttempts, problems);
        }
        throw new LlmException("No valid " + type.getSimpleName() + " after " + maxAttempts + " attempts; last problems: "
                + problems, null);
    }

    /** One model call; returns the text, or {@code null} when the model stopped without a usable answer. */
    private @Nullable String call(String systemPrompt, String userPrompt, String schema) {
        ChatResponse response;
        try {
            response = chatClient.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .options(defaults.mutate().outputSchema(schema)) // a fresh builder per call: builders are mutable
                    .call()
                    .chatResponse();
        } catch (RuntimeException e) {
            throw new LlmException("LLM call failed: " + e.getClass().getSimpleName(), e);
        }
        Generation generation = response == null ? null : response.getResult();
        if (generation == null) {
            return null;
        }
        String finishReason = generation.getMetadata().getFinishReason();
        if (finishReason != null && finishReason.toLowerCase(Locale.ROOT).contains("refusal")) {
            throw new LlmException("LLM declined the request (stop reason: refusal)", null);
        }
        return generation.getOutput().getText();
    }

    private <T> List<String> check(T value, Function<T, List<String>> rules) {
        List<String> problems = new ArrayList<>();
        validator.validate(value).stream()
                .sorted(Comparator.comparing((ConstraintViolation<T> v) -> v.getPropertyPath().toString()))
                .forEach(v -> problems.add(v.getPropertyPath() + ": " + v.getMessage()));
        problems.addAll(rules.apply(value));
        return problems;
    }

    private static String withFeedback(String userPrompt, List<String> problems) {
        if (problems.isEmpty()) {
            return userPrompt;
        }
        return userPrompt + "\n\nYour previous answer was rejected for these reasons:\n- "
                + String.join("\n- ", problems) + "\nAnswer again, fixing every point.";
    }
}
