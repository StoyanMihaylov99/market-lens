package com.service.market_lens.ai;

import com.anthropic.models.messages.OutputConfig;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for the LLM. Spring AI creates exactly one {@link ChatModel}, chosen by {@code spring.ai.model.chat}
 * ({@code anthropic} or {@code ollama}); this class adds the provider-specific defaults on top.
 */
@Configuration(proxyBeanMethods = false)
class AiConfiguration {

    private static final Logger log = LoggerFactory.getLogger(AiConfiguration.class);

    @Bean
    ChatClient chatClient(ChatClient.Builder builder) {
        return builder.build();
    }

    /**
     * Per-provider defaults. Current Claude models reject {@code temperature} (400), so Claude gets an effort level
     * instead; local models get a low temperature. Both support native structured output (a JSON schema).
     */
    @Bean
    StructuredOutputChatOptions structuredOutputOptions(ChatModel chatModel, AiProperties properties) {
        ChatOptions defaults = chatModel.getOptions(); // the options ChatClient merges every request into
        StructuredOutputChatOptions options = switch (chatModel) {
            case AnthropicChatModel ignored -> ((AnthropicChatOptions) defaults).mutate()
                    .effort(effort(properties.anthropicEffort()))
                    .build();
            case OllamaChatModel ignored -> ((OllamaChatOptions) defaults).mutate()
                    .temperature(properties.ollamaTemperature().doubleValue())
                    .build();
            default -> throw new IllegalStateException("Unsupported chat model " + chatModel.getClass().getName()
                    + "; set spring.ai.model.chat to anthropic or ollama");
        };
        log.info("LLM: {} model {}", chatModel.getClass().getSimpleName(), options.getModel());
        return options;
    }

    @Bean
    StructuredOutputClient structuredOutputClient(ChatClient chatClient, StructuredOutputChatOptions options,
                                                  jakarta.validation.Validator validator, AiProperties properties) {
        return new ChatClientStructuredOutput(chatClient, options, validator, properties.maxAttempts());
    }

    private static OutputConfig.Effort effort(AiProperties.Effort effort) {
        return switch (effort) {
            case LOW -> OutputConfig.Effort.LOW;
            case MEDIUM -> OutputConfig.Effort.MEDIUM;
            case HIGH -> OutputConfig.Effort.HIGH;
        };
    }
}
