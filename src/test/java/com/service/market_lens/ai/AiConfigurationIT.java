package com.service.market_lens.ai;

import com.anthropic.models.messages.OutputConfig;
import com.service.market_lens.TestDatabase;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/** Provider selection and provider-specific defaults, on the real Spring AI auto-configuration. No network. */
class AiConfigurationIT {

    @Nested
    @SpringBootTest(properties = {"spring.ai.model.chat=anthropic", "spring.ai.anthropic.api-key=test-key"})
    @Import(TestDatabase.class)
    @Testcontainers(disabledWithoutDocker = true)
    class Anthropic {

        @Autowired
        ChatModel chatModel;

        @Autowired
        StructuredOutputChatOptions options;

        @Test
        void claudeGetsEffortAndNoTemperature() {
            var claude = (AnthropicChatOptions) options;
            assertThat(claude.getModel()).isEqualTo("claude-opus-5-5");
            assertThat(claude.getMaxTokens()).isEqualTo(16000);
            assertThat(claude.getOutputConfig().effort()).contains(OutputConfig.Effort.MEDIUM);
            assertThat(claude.getTemperature()).as("current Claude models reject temperature").isNull();
        }

        @Test
        void schemaAndEffortSurviveTheMergeChatClientDoes() {
            // what DefaultChatClientUtils does per request: model options, combined with the request's builder
            var merged = (AnthropicChatOptions) chatModel.getOptions().mutate()
                    .combineWith(options.mutate().outputSchema("{\"type\":\"object\"}"))
                    .build();
            assertThat(merged.getOutputSchema()).isEqualTo("{\"type\":\"object\"}");
            assertThat(merged.getOutputConfig().effort()).contains(OutputConfig.Effort.MEDIUM);
            assertThat(merged.getTemperature()).isNull();
        }
    }

    @Nested
    @SpringBootTest // default provider: ollama
    @Import(TestDatabase.class)
    @Testcontainers(disabledWithoutDocker = true)
    class Ollama {

        @Autowired
        StructuredOutputChatOptions options;

        @Test
        void localModelGetsLowTemperature() {
            var ollama = (OllamaChatOptions) options;
            assertThat(ollama.getModel()).isEqualTo("llama3.2");
            assertThat(ollama.getTemperature()).isEqualTo(0.1);
        }
    }
}
