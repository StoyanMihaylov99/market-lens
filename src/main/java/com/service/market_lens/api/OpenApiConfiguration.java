package com.service.market_lens.api;

import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.ExternalDocumentation;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;

/**
 * The OpenAPI document ({@code /v3/api-docs}, Swagger UI at {@code /swagger-ui.html}). springdoc builds it from the
 * controllers; this adds the API info, the shared examples and record-based {@code required} lists.
 * <p>
 * OpenAPI annotations are used only in {@code api/} (ArchitectureTest): the domain records they describe stay free of
 * documentation dependencies, which is why field-level details are derived from the records instead of annotated.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    /** Examples referenced by the controllers' annotations as {@code #/components/examples/<file name>}. */
    static final String EXAMPLES_LOCATION = "classpath:openapi/examples/*.json";

    private static final String DESCRIPTION = """
            Stock analysis: metrics and a rule-based score computed in code, interpreted by a language model.

            **Not financial advice.** For information only. Computed from third-party data that may be incomplete \
            or delayed; the language model can be wrong.

            - Every number, the score and the confidence come from code; the model writes only the text fields of \
            `/analysis` and may move the recommendation by one step, with a reason.
            - Ratios, growth rates, margins and surprises are decimal fractions (`0.04` = 4%) with 4 decimal places. \
            A metric whose inputs are missing or meaningless is `null`.
            - Errors are RFC 9457 problem details (`application/problem+json`). `503` means the market data provider \
            is unavailable or out of quota, `502` that the language model failed; `Retry-After` is set when known.
            - Results are cached (provider data 15 min to 24 h, analyses 60 min by default).
            """;

    @Bean
    OpenAPI marketLensOpenApi(ObjectProvider<BuildProperties> build) {
        BuildProperties properties = build.getIfAvailable();
        return new OpenAPI()
                .info(new Info()
                        .title("MarketLens API")
                        .version(properties == null ? "dev" : properties.getVersion())
                        .description(DESCRIPTION)
                        .license(new License().name("MIT").identifier("MIT")))
                .externalDocs(new ExternalDocumentation()
                        .description("README")
                        .url("https://github.com/StoyanMihaylov99/market-lens#readme"));
    }

    /** Required and nullable properties from the records' nullability, see {@link RecordSchemaConverter}. */
    @Bean
    ModelConverter recordSchemaConverter() {
        return new RecordSchemaConverter();
    }

    /**
     * {@link org.springframework.http.ProblemDetail}'s extra {@code properties} map is serialized as top-level members,
     * not as a {@code properties} object, and this API sets none: take it out of the schema.
     */
    @Bean
    OpenApiCustomizer problemDetailSchema() {
        return openApi -> {
            var schemas = openApi.getComponents() == null ? null : openApi.getComponents().getSchemas();
            var problem = schemas == null ? null : schemas.get("ProblemDetail");
            if (problem != null && problem.getProperties() != null) {
                problem.getProperties().remove("properties");
                problem.setDescription("RFC 9457 problem details");
            }
        };
    }

    /**
     * Adds every file in {@value #EXAMPLES_LOCATION} as a named example. A file holds {@code summary} and
     * {@code value}; {@code OpenApiExamplesTest} and {@code ProblemExamplesTest} check each value against the real
     * response record or error answer. A missing or unreadable file fails startup.
     */
    @Bean
    OpenApiCustomizer sharedExamples() {
        JsonMapper json = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
        Resource[] files = exampleFiles();
        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            for (Resource file : files) {
                String name = Objects.requireNonNull(file.getFilename()).replaceFirst("\\.json$", "");
                try (InputStream in = file.getInputStream()) {
                    Map<?, ?> content = json.readValue(in, Map.class);
                    openApi.getComponents().addExamples(name, new Example()
                            .summary((String) content.get("summary"))
                            .value(content.get("value")));
                } catch (IOException | JacksonException e) {
                    throw new IllegalStateException("Unreadable OpenAPI example " + name, e);
                }
            }
        };
    }

    private static Resource[] exampleFiles() {
        try {
            Resource[] files = new PathMatchingResourcePatternResolver().getResources(EXAMPLES_LOCATION);
            Arrays.sort(files, Comparator.comparing(Resource::getFilename));
            return files;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list OpenAPI examples", e);
        }
    }
}
