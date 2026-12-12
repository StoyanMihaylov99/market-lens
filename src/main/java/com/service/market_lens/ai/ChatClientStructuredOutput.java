package com.service.market_lens.ai;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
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
 * Provider failures (unreachable, bad key, rate limit after the client's own retries) are not retried here: another
 * attempt would fail the same way, slower. They become an {@link LlmException} at once. Transient errors are retried
 * by the provider client itself ({@code spring.ai.anthropic.max-retries}, {@code spring.ai.retry.*} for Ollama) and
 * each request is bounded by its timeout ({@code spring.ai.anthropic.timeout}, {@code spring.http.clients.read-timeout}).
 * <p>
 * Every model call goes through a Resilience4j circuit breaker ({@code resilience4j.circuitbreaker.instances.llm}):
 * after repeated provider failures it opens, and requests fail at once with {@link LlmException} instead of waiting
 * for timeouts. Invalid output does not count: the provider answered, the answer was just wrong.
 */
final class ChatClientStructuredOutput implements StructuredOutputClient {

    private static final Logger log = LoggerFactory.getLogger(ChatClientStructuredOutput.class);

    private final ChatClient chatClient;
    private final StructuredOutputChatOptions defaults;
    private final Validator validator;
    private final int maxAttempts;
    private final CircuitBreaker circuitBreaker;

    ChatClientStructuredOutput(ChatClient chatClient, StructuredOutputChatOptions defaults, Validator validator,
                               int maxAttempts, CircuitBreaker circuitBreaker) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1: " + maxAttempts);
        }
        this.chatClient = chatClient;
        this.defaults = defaults;
        this.validator = validator;
        this.maxAttempts = maxAttempts;
        this.circuitBreaker = circuitBreaker;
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
            response = circuitBreaker.executeSupplier(() -> chatClient.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .options(defaults.mutate().outputSchema(schema)) // a fresh builder per call: builders are mutable
                    .call()
                    .chatResponse());
        } catch (CallNotPermittedException e) {
            throw new LlmException("LLM circuit breaker open: not calling the model after repeated failures", null);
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
