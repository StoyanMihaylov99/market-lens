package com.service.market_lens.api;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The success examples in the OpenAPI document are real response shapes: each one reads into its response record with
 * no unknown and no missing field, and writes back unchanged. A renamed or added field fails here, not in a client.
 * (The problem examples are checked against the exception handler by {@link ProblemExamplesTest}.)
 */
class OpenApiExamplesTest {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private static final Map<String, Class<?>> RESPONSE_EXAMPLES = Map.of(
            "analysis-aapl", AnalysisResponse.class,
            "fundamentals-aapl", FundamentalsResponse.class,
            "market-overview", MarketOverviewResponse.class,
            "analysis-history-aapl", AnalysisHistoryResponse.class,
            "watchlist-tech", WatchlistResponse.class,
            "watchlists", WatchlistResponse[].class);

    static Stream<Arguments> responseExamples() {
        return RESPONSE_EXAMPLES.entrySet().stream().map(e -> Arguments.of(e.getKey(), e.getValue()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("responseExamples")
    void exampleRoundTripsThroughItsRecord(String name, Class<?> type) throws IOException {
        JsonNode example = example(name);
        assertThat(example.path("summary").asString()).isNotBlank();
        JsonNode value = example.path("value");

        Object response = JSON.treeToValue(value, type);

        assertThat(JSON.readTree(JSON.writeValueAsString(response))).isEqualTo(value);
    }

    @Test
    void everyExampleFileIsChecked() throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver()
                .getResources(OpenApiConfiguration.EXAMPLES_LOCATION);

        assertThat(Arrays.stream(files).map(file -> file.getFilename().replaceFirst("\\.json$", "")))
                .allSatisfy(name -> assertThat(RESPONSE_EXAMPLES.containsKey(name)
                        || ProblemExamplesTest.PROBLEM_EXAMPLES.contains(name)).as(name).isTrue());
    }

    static JsonNode example(String name) throws IOException {
        try (InputStream in = OpenApiExamplesTest.class.getResourceAsStream("/openapi/examples/" + name + ".json")) {
            assertThat(in).as(name).isNotNull();
            return JSON.readTree(in);
        }
    }
}
