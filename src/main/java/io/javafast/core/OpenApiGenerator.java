package io.javafast.core;

import io.javafast.annotation.HttpMethod;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Generates an OpenAPI 3.1 spec from registered routes.
 * Typed routes (those with request/response classes) get full schemas.
 * Untyped routes get minimal entries so the spec is always complete.
 */
public class OpenApiGenerator {

    private final String title;
    private final String version;

    public OpenApiGenerator(String title, String version) {
        this.title = title;
        this.version = version;
    }

    public Map<String, Object> generate(List<Route> routes) {
        var spec = new LinkedHashMap<String, Object>();
        spec.put("openapi", "3.1.0");
        spec.put("info", Map.of("title", title, "version", version));

        var paths = new LinkedHashMap<String, Object>();
        var schemas = new LinkedHashMap<String, Object>();

        for (Route route : routes) {
            String path = toOpenApiPath(route.getPathPattern());
            String method = route.getMethod().name().toLowerCase();

            var operation = new LinkedHashMap<String, Object>();
            operation.put("operationId", buildOperationId(method, path));

            // Path parameters
            List<Map<String, Object>> params = extractPathParams(route.getPathPattern());
            if (!params.isEmpty()) {
                operation.put("parameters", params);
            }

            // Request body (typed routes only)
            if (route.getRequestType() != null && route.getRequestType() != Void.class) {
                String schemaName = route.getRequestType().getSimpleName();
                schemas.put(schemaName, buildSchema(route.getRequestType()));
                operation.put("requestBody", Map.of(
                        "required", true,
                        "content", Map.of(
                                "application/json", Map.of(
                                        "schema", Map.of("$ref", "#/components/schemas/" + schemaName)
                                )
                        )
                ));
            }

            // Response
            var responseSchema = new LinkedHashMap<String, Object>();
            if (route.getResponseType() != null && route.getResponseType() != Void.class) {
                String schemaName = route.getResponseType().getSimpleName();
                schemas.put(schemaName, buildSchema(route.getResponseType()));
                responseSchema.put("description", "Successful response");
                responseSchema.put("content", Map.of(
                        "application/json", Map.of(
                                "schema", Map.of("$ref", "#/components/schemas/" + schemaName)
                        )
                ));
            } else {
                responseSchema.put("description", "Successful response");
            }
            operation.put("responses", Map.of("200", responseSchema));

            // Add to path (paths can have multiple methods)
            @SuppressWarnings("unchecked")
            var pathItem = (Map<String, Object>) paths.computeIfAbsent(path, k -> new LinkedHashMap<>());
            pathItem.put(method, operation);
        }

        spec.put("paths", paths);
        if (!schemas.isEmpty()) {
            spec.put("components", Map.of("schemas", schemas));
        }
        return spec;
    }

    private Map<String, Object> buildSchema(Class<?> clazz) {
        if (clazz.isRecord()) {
            var props = new LinkedHashMap<String, Object>();
            var required = new ArrayList<String>();

            for (RecordComponent comp : clazz.getRecordComponents()) {
                props.put(comp.getName(), typeSchema(comp.getGenericType()));
                required.add(comp.getName());
            }

            var schema = new LinkedHashMap<String, Object>();
            schema.put("type", "object");
            schema.put("properties", props);
            if (!required.isEmpty()) {
                schema.put("required", required);
            }
            return schema;
        }

        if (clazz.isEnum()) {
            var constants = new ArrayList<String>();
            for (var c : clazz.getEnumConstants()) {
                constants.add(c.toString());
            }
            return Map.of("type", "string", "enum", constants);
        }

        return typeSchema(clazz);
    }

    private Map<String, Object> typeSchema(Type type) {
        if (type instanceof ParameterizedType pt) {
            Class<?> rawType = (Class<?>) pt.getRawType();

            if (List.class.isAssignableFrom(rawType) || Collection.class.isAssignableFrom(rawType)) {
                Type itemType = pt.getActualTypeArguments()[0];
                return Map.of("type", "array", "items", typeSchema(itemType));
            }

            if (Map.class.isAssignableFrom(rawType)) {
                Type valueType = pt.getActualTypeArguments()[1];
                return Map.of("type", "object", "additionalProperties", typeSchema(valueType));
            }
        }

        if (type instanceof Class<?> clazz) {
            if (clazz == String.class)                                    return Map.of("type", "string");
            if (clazz == int.class    || clazz == Integer.class)          return Map.of("type", "integer", "format", "int32");
            if (clazz == long.class   || clazz == Long.class)             return Map.of("type", "integer", "format", "int64");
            if (clazz == float.class  || clazz == Float.class)            return Map.of("type", "number", "format", "float");
            if (clazz == double.class || clazz == Double.class)           return Map.of("type", "number", "format", "double");
            if (clazz == boolean.class || clazz == Boolean.class)         return Map.of("type", "boolean");
            if (clazz == LocalDate.class)                                 return Map.of("type", "string", "format", "date");
            if (clazz == LocalDateTime.class || clazz == Instant.class)   return Map.of("type", "string", "format", "date-time");
            if (clazz == UUID.class)                                      return Map.of("type", "string", "format", "uuid");

            if (clazz.isRecord()) {
                return Map.of("$ref", "#/components/schemas/" + clazz.getSimpleName());
            }

            if (clazz.isEnum()) {
                var constants = new ArrayList<String>();
                for (var c : clazz.getEnumConstants()) constants.add(c.toString());
                return Map.of("type", "string", "enum", constants);
            }

            return Map.of("type", "object");
        }

        return Map.of("type", "object");
    }

    private String toOpenApiPath(String pattern) {
        return pattern;
    }

    private String buildOperationId(String method, String path) {
        String clean = path.replaceAll("[{}]", "")
                .replaceAll("/", "_")
                .replaceAll("^_", "");
        if (clean.isEmpty()) clean = "root";
        return method + "_" + clean;
    }

    private List<Map<String, Object>> extractPathParams(String pattern) {
        List<Map<String, Object>> params = new ArrayList<>();
        for (String segment : pattern.split("/")) {
            if (segment.startsWith("{") && segment.endsWith("}")) {
                String name = segment.substring(1, segment.length() - 1);
                params.add(Map.of(
                        "name", name,
                        "in", "path",
                        "required", true,
                        "schema", Map.of("type", "string")
                ));
            }
        }
        return params;
    }
}