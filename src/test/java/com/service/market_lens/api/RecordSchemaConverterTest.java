package com.service.market_lens.api;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.media.Schema;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Nullability from record components to OpenAPI 3.1 schemas, without Spring. */
class RecordSchemaConverterTest {

    enum Color { RED, GREEN }

    record Part(String id) {
    }

    record Sample(String name, @Nullable String note, int count, @Nullable Color color, @Nullable Part part,
                  Part mainPart) {
    }

    private static Map<String, Schema> resolve() {
        ModelConverters converters = new ModelConverters(true);   // OpenAPI 3.1
        converters.addConverter(new RecordSchemaConverter());
        return converters.readAll(Sample.class);
    }

    @Test
    void nonNullableComponentsAreRequired() {
        assertThat(resolve().get("Sample").getRequired()).containsExactlyInAnyOrder("name", "count", "mainPart");
    }

    @Test
    void nullableScalarsAndEnumsAllowNull() {
        Map<String, Schema> properties = resolve().get("Sample").getProperties();

        assertThat(properties.get("note").getTypes()).containsExactly("string", "null");
        assertThat(properties.get("color").getTypes()).containsExactly("string", "null");
        assertThat(properties.get("color").getEnum()).containsExactly("RED", "GREEN", null);
    }

    @Test
    void nullableReferenceBecomesOneOfWithNull() {
        Map<String, Schema> properties = resolve().get("Sample").getProperties();
        Schema<?> part = properties.get("part");

        assertThat(part.get$ref()).isNull();
        assertThat(part.getOneOf()).hasSize(2);
        assertThat(part.getOneOf().get(0).get$ref()).isEqualTo("#/components/schemas/Part");
        assertThat(part.getOneOf().get(1).getTypes()).isEqualTo(Set.of("null"));
        assertThat(properties.get("mainPart").get$ref())
                .isEqualTo("#/components/schemas/Part");
    }

    @Test
    void nestedRecordsAreCompletedToo() {
        assertThat(resolve().get("Part").getRequired()).containsExactly("id");
    }

    @Test
    void completingTwiceChangesNothing() {
        Schema<?> model = resolve().get("Sample");
        RecordSchemaConverter.complete(Sample.class, model);

        assertThat(model.getRequired()).containsExactlyInAnyOrder("name", "count", "mainPart");
        assertThat(model.getProperties().get("color").getEnum()).containsExactly("RED", "GREEN", null);
        assertThat(model.getProperties().get("note").getTypes()).containsExactly("string", "null");
    }

    @Test
    void recordWithOnlyNullableComponentsHasNoRequiredList() {
        record AllOptional(@Nullable String a) {
        }
        Schema<?> model = new Schema<>().addProperty("a", new Schema<>().type("string"));

        RecordSchemaConverter.complete(AllOptional.class, model);

        assertThat(model.getRequired()).isNull();
        assertThat(model.getProperties().get("a").getTypes()).containsExactly("string", "null");
    }
}
