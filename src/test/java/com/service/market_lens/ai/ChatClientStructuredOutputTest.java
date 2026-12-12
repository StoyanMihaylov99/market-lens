package com.service.market_lens.ai;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;
import org.springframework.ai.ollama.api.OllamaChatOptions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The retry/validation loop against a scripted fake model: real ChatClient, no network. */
class ChatClientStructuredOutputTest {

    record Answer(@NotBlank String text, int number) {
    }

    private static final jakarta.validation.ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();
    private static final Function<Answer, List<String>> NO_RULES = a -> List.of();

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    /** Replies with the scripted texts in order (or throws a scripted exception) and records every prompt. */
    static final class ScriptedModel implements ChatModel {
        final Deque<Object> replies = new ArrayDeque<>();
        final List<Prompt> prompts = new ArrayList<>();

        ScriptedModel reply(String text) {
            replies.add(text);
            return this;
        }

        ScriptedModel fail(RuntimeException e) {
            replies.add(e);
            return this;
        }

        ScriptedModel refuse() {
            replies.add(new Generation(new AssistantMessage(""),
                    ChatGenerationMetadata.builder().finishReason("refusal").build()));
            return this;
        }

        /** Like a real provider model: its own options type, which request options are merged into. */
        @Override
        public ChatOptions getOptions() {
            return OllamaChatOptions.builder().model("test-model").build();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            Object next = replies.removeFirst();
            if (next instanceof RuntimeException e) {
                throw e;
            }
            Generation generation = next instanceof Generation g ? g : new Generation(new AssistantMessage((String) next));
            return new ChatResponse(List.of(generation));
        }

        String userText(int call) {
            return prompts.get(call).getUserMessage().getText();
        }
    }

    private final ScriptedModel model = new ScriptedModel();

    /** Opens after 2 calls if both failed; stays open for the whole test. */
    private final CircuitBreaker circuitBreaker = CircuitBreaker.of("llm-test", CircuitBreakerConfig.custom()
            .slidingWindowSize(2)
            .minimumNumberOfCalls(2)
            .failureRateThreshold(100)
            .waitDurationInOpenState(java.time.Duration.ofHours(1))
            .build());

    private StructuredOutputClient client(int maxAttempts) {
        StructuredOutputChatOptions defaults = OllamaChatOptions.builder().model("test-model").build();
        return new ChatClientStructuredOutput(ChatClient.builder(model).build(), defaults, VALIDATOR, maxAttempts,
                circuitBreaker);
    }

    @Test
    void validAnswerOnFirstAttempt() {
        model.reply("{\"text\": \"hello\", \"number\": 7}");

        Answer answer = client(3).generate("system", "user", Answer.class, NO_RULES);

        assertThat(answer).isEqualTo(new Answer("hello", 7));
        assertThat(model.prompts).hasSize(1);
        assertThat(model.prompts.getFirst().getSystemMessage().getText()).isEqualTo("system");
        assertThat(model.userText(0)).isEqualTo("user");
    }

    @Test
    void sendsTheJsonSchemaAsNativeStructuredOutput() {
        model.reply("{\"text\": \"hello\", \"number\": 7}");

        client(3).generate("system", "user", Answer.class, NO_RULES);

        var options = (StructuredOutputChatOptions) model.prompts.getFirst().getOptions();
        assertThat(options.getOutputSchema()).contains("\"text\"", "\"number\"", "\"additionalProperties\":false");
        assertThat(options.getModel()).isEqualTo("test-model");
    }

    @Test
    void malformedJsonIsRetriedWithFeedback() {
        model.reply("not json at all").reply("{\"text\": \"fixed\", \"number\": 1}");

        Answer answer = client(3).generate("system", "user", Answer.class, NO_RULES);

        assertThat(answer.text()).isEqualTo("fixed");
        assertThat(model.userText(1)).startsWith("user").contains("rejected", "not valid JSON");
    }

    @Test
    void beanValidationFailureIsRetriedWithFeedback() {
        model.reply("{\"text\": \"\", \"number\": 1}").reply("{\"text\": \"ok\", \"number\": 1}");

        client(3).generate("system", "user", Answer.class, NO_RULES);

        assertThat(model.userText(1)).contains("- text: must not be blank");
    }

    @Test
    void callerRulesAreRetriedWithFeedback() {
        model.reply("{\"text\": \"a\", \"number\": 99}").reply("{\"text\": \"a\", \"number\": 3}");
        Function<Answer, List<String>> small = a -> a.number() > 10 ? List.of("number must be at most 10") : List.of();

        Answer answer = client(3).generate("system", "user", Answer.class, small);

        assertThat(answer.number()).isEqualTo(3);
        assertThat(model.userText(1)).contains("- number must be at most 10");
    }

    @Test
    void persistentlyInvalidOutputFailsAfterMaxAttempts() {
        model.reply("x").reply("y").reply("z").reply("{\"text\": \"never reached\", \"number\": 1}");

        assertThatThrownBy(() -> client(3).generate("system", "user", Answer.class, NO_RULES))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("after 3 attempts")
                .hasMessageNotContaining("user"); // no prompt text in messages
        assertThat(model.prompts).hasSize(3);
    }

    @Test
    void providerFailureIsNotRetried() {
        model.fail(new IllegalStateException("connection refused"));

        assertThatThrownBy(() -> client(3).generate("system", "user", Answer.class, NO_RULES))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("IllegalStateException")
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(model.prompts).hasSize(1);
    }

    @Test
    void refusalIsNotRetried() {
        model.refuse();

        assertThatThrownBy(() -> client(3).generate("system", "user", Answer.class, NO_RULES))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("refusal");
        assertThat(model.prompts).hasSize(1);
    }

    @Test
    void maxAttemptsMustBePositive() {
        assertThatThrownBy(() -> client(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void repeatedProviderFailuresOpenTheCircuitAndLaterCallsFailWithoutCallingTheModel() {
        model.fail(new IllegalStateException("down")).fail(new IllegalStateException("down"));
        var client = client(3);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.generate("system", "user", Answer.class, NO_RULES))
                    .isInstanceOf(LlmException.class);
        }
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThatThrownBy(() -> client.generate("system", "user", Answer.class, NO_RULES))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("circuit breaker open");
        assertThat(model.prompts).as("the open circuit kept the third request away from the model").hasSize(2);
    }

    @Test
    void invalidOutputDoesNotCountAgainstTheCircuit() {
        model.reply("not json").reply("not json").reply("not json").reply("not json");
        var client = client(2);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.generate("system", "user", Answer.class, NO_RULES))
                    .isInstanceOf(LlmException.class)
                    .hasMessageContaining("No valid");
        }
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(circuitBreaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }
}
