package com.service.market_lens.api;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Completes the schemas of our records from the nullability they already declare (JSpecify {@link Nullable} on record
 * components), so clients generated from the OpenAPI document (Phase 10) get exact types:
 * <ul>
 *   <li>a component without {@code @Nullable} is {@code required} (always present, never {@code null});</li>
 *   <li>a {@code @Nullable} one is optional and also allows {@code null} (OpenAPI 3.1: {@code "null"} added to its
 *       types, or {@code oneOf} with {@code null} for a reference). Jackson sends it as {@code null}, not left out.</li>
 * </ul>
 * Reading the records avoids repeating their nullability in {@code @Schema} annotations, which the domain packages may
 * not use.
 */
class RecordSchemaConverter implements ModelConverter {

    private static final String OWN_PACKAGE = "com.service.market_lens";
    private static final String COMPONENT_REF = "#/components/schemas/";
    private static final String NULL = "null";

    @Override
    public @Nullable Schema resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        if (!chain.hasNext()) {
            return null;
        }
        Schema<?> schema = chain.next().resolve(type, context, chain);
        Class<?> raw = Json.mapper().constructType(type.getType()).getRawClass();
        if (schema != null && raw.isRecord() && raw.getPackageName().startsWith(OWN_PACKAGE)) {
            Schema<?> model = definition(schema, context);
            if (model != null && model.getProperties() != null) {
                complete(raw, model);
            }
        }
        return schema;
    }

    /** The schema itself, or the component it refers to (swagger returns a {@code $ref} for named models). */
    private static @Nullable Schema<?> definition(Schema<?> schema, ModelConverterContext context) {
        String ref = schema.get$ref();
        if (ref == null) {
            return schema;
        }
        return context.getDefinedModels().get(ref.startsWith(COMPONENT_REF) ? ref.substring(COMPONENT_REF.length()) : ref);
    }

    static void complete(Class<?> record, Schema<?> model) {
        Map<String, Schema> properties = model.getProperties();
        List<String> required = new ArrayList<>();
        for (RecordComponent component : record.getRecordComponents()) {
            String name = component.getName();
            Schema<?> property = properties.get(name);
            if (property == null) {
                continue;
            }
            if (component.getAnnotatedType().isAnnotationPresent(Nullable.class)) {
                properties.put(name, allowNull(property));
            } else {
                required.add(name);
            }
        }
        model.setRequired(required.isEmpty() ? null : required);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Schema<?> allowNull(Schema property) {
        if (property.get$ref() != null) {
            return new Schema<>()
                    .description(property.getDescription())
                    .oneOf(List.of(new Schema<>().$ref(property.get$ref()), new Schema<>().types(Set.of(NULL))));
        }
        Set<String> types = new LinkedHashSet<>();
        if (property.getTypes() != null) {
            types.addAll(property.getTypes());
        } else if (property.getType() != null) {
            types.add(property.getType());
        }
        if (!types.isEmpty()) {
            types.add(NULL);
            property.setTypes(types);
        }
        if (property.getEnum() != null && !property.getEnum().contains(null)) {
            property.addEnumItemObject(null);    // an enum constrains the value too: null must be listed
        }
        return property;
    }
}
