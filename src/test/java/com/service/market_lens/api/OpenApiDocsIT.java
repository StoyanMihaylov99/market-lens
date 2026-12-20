package com.service.market_lens.api;

import com.service.market_lens.TestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The OpenAPI document as the running app serves it (full context, springdoc included). Also writes it to
 * {@code target/openapi.json}, which CI keeps as an artifact (for reviewing API changes and generating clients).
 */
@SpringBootTest
@Import(TestDatabase.class)
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureMockMvc
class OpenApiDocsIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Every operation ("method path") and its documented status codes: one per outcome ApiExceptionHandler can produce
     * for it.
     */
    private static final Map<String, Set<String>> RESPONSES = Map.ofEntries(
            Map.entry("get /api/v1/analysis/{ticker}", Set.of("200", "400", "404", "429", "502", "503", "500")),
            Map.entry("get /api/v1/analysis/{ticker}/history", Set.of("200", "400", "503", "500")),
            Map.entry("get /api/v1/companies/{ticker}/fundamentals", Set.of("200", "400", "404", "503", "500")),
            Map.entry("get /api/v1/market/overview", Set.of("200", "503", "500")),
            Map.entry("post /api/v1/watchlists", Set.of("201", "400", "503", "500")),
            Map.entry("get /api/v1/watchlists", Set.of("200", "503", "500")),
            Map.entry("get /api/v1/watchlists/{id}", Set.of("200", "400", "404", "503", "500")),
            Map.entry("delete /api/v1/watchlists/{id}", Set.of("204", "400", "404", "503", "500")),
            Map.entry("put /api/v1/watchlists/{id}/tickers/{ticker}", Set.of("200", "400", "404", "409", "503", "500")),
            Map.entry("delete /api/v1/watchlists/{id}/tickers/{ticker}", Set.of("200", "400", "404", "503", "500")));

    private static final Set<String> SUCCESS = Set.of("200", "201", "204");

    @Autowired
    MockMvcTester mvc;

    private JsonNode apiDocs() throws IOException {
        String body = mvc.get().uri("/v3/api-docs").exchange().getResponse().getContentAsString();
        Path file = Path.of("target", "openapi.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, body);
        return JSON.readTree(body);
    }

    @Test
    void documentsTheRestApiOnly() throws IOException {
        JsonNode docs = apiDocs();

        assertThat(docs.path("openapi").asString()).startsWith("3.1");
        List<String> operations = new ArrayList<>();
        docs.path("paths").properties().forEach(path -> path.getValue().propertyNames()
                .forEach(method -> operations.add(method + " " + path.getKey())));
        assertThat(operations).containsExactlyInAnyOrderElementsOf(RESPONSES.keySet());
    }

    @Test
    void infoCarriesVersionLicenseAndDisclaimer() throws IOException {
        JsonNode info = apiDocs().path("info");

        assertThat(info.path("title").asString()).isEqualTo("MarketLens API");
        assertThat(info.path("version").asString()).isNotBlank();
        assertThat(info.path("license").path("identifier").asString()).isEqualTo("MIT");
        assertThat(info.path("description").asString()).contains("Not financial advice");
    }

    @Test
    void everyEndpointDocumentsItsErrorsAsProblemDetails() throws IOException {
        JsonNode paths = apiDocs().path("paths");

        RESPONSES.forEach((operation, codes) -> {
            String[] methodAndPath = operation.split(" ");
            JsonNode responses = paths.path(methodAndPath[1]).path(methodAndPath[0]).path("responses");
            assertThat(responses.propertyNames()).as(operation).containsExactlyInAnyOrderElementsOf(codes);
            codes.stream().filter(code -> !SUCCESS.contains(code)).forEach(code -> assertThat(
                    responses.path(code).path("content").path(ApiDocs.PROBLEM_JSON).path("schema").path("$ref")
                            .asString())
                    .as(operation + " " + code).isEqualTo("#/components/schemas/ProblemDetail"));
        });
    }

    @Test
    void everyReferencedExampleExists() throws IOException {
        JsonNode docs = apiDocs();
        List<String> refs = new ArrayList<>();
        collectExampleRefs(docs.path("paths"), refs);

        assertThat(refs).isNotEmpty();
        assertThat(refs).allSatisfy(ref -> assertThat(docs.path("components").path("examples")
                .has(ref.substring("#/components/examples/".length()))).as(ref).isTrue());
    }

    @Test
    void nullabilityComesFromTheRecords() throws IOException {
        JsonNode schemas = apiDocs().path("components").path("schemas");
        JsonNode analysis = schemas.path("AnalysisResponse");

        assertThat(StreamSupport.stream(analysis.path("required").spliterator(), false).map(JsonNode::asString))
                .contains("ticker", "recommendation", "confidence", "metrics", "summary", "disclaimer")
                .doesNotContain("deviationReason", "score", "market");
        assertThat(analysis.path("properties").path("deviationReason").path("type").toString())
                .isEqualTo("[\"string\",\"null\"]");
        assertThat(analysis.path("properties").path("market").path("oneOf").toString())
                .contains("#/components/schemas/AnalysisMarket", "\"null\"");
        assertThat(schemas.path("ProblemDetail").path("properties").has("properties")).isFalse();
    }

    @Test
    void swaggerUiIsServed() {
        assertThat(mvc.get().uri("/swagger-ui.html")).hasStatus3xxRedirection()
                .hasRedirectedUrl("/swagger-ui/index.html");
    }

    private static void collectExampleRefs(JsonNode node, List<String> refs) {
        if (node.isObject()) {
            JsonNode ref = node.get("$ref");
            if (ref != null && ref.asString().startsWith("#/components/examples/")) {
                refs.add(ref.asString());
            }
            node.values().forEach(child -> collectExampleRefs(child, refs));
        } else if (node.isArray()) {
            node.forEach(child -> collectExampleRefs(child, refs));
        }
    }
}
