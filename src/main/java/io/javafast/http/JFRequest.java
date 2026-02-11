package io.javafast.http;

import org.eclipse.jetty.io.Content;
import org.eclipse.jetty.server.Request;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Simplified request wrapper over Jetty 12's core Request API.
 * No servlet dependency.
 */
public class JFRequest {

    private final Request raw;
    private final Map<String, String> pathVariables;
    private String cachedBody;

    public JFRequest(Request raw, Map<String, String> pathVariables) {
        this.raw = raw;
        this.pathVariables = pathVariables != null ? pathVariables : Map.of();
    }

    // --- Path Variables ---

    public String pathVar(String name) {
        return pathVariables.get(name);
    }

    public int pathVarAsInt(String name) {
        return Integer.parseInt(pathVariables.get(name));
    }

    public long pathVarAsLong(String name) {
        return Long.parseLong(pathVariables.get(name));
    }

    public Map<String, String> pathVars() {
        return Collections.unmodifiableMap(pathVariables);
    }

    // --- Query Parameters ---

    public String query(String name) {
        List<String> values = Request.extractQueryParameters(raw).getValues(name);
        return (values != null && !values.isEmpty()) ? values.getFirst() : null;
    }

    public String query(String name, String defaultValue) {
        String val = query(name);
        return val != null ? val : defaultValue;
    }

    public int queryAsInt(String name, int defaultValue) {
        String val = query(name);
        if (val == null) return defaultValue;
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public Map<String, String> queryParams() {
        Map<String, String> params = new HashMap<>();
        var fields = Request.extractQueryParameters(raw);
        for (var field : fields) {
            params.put(field.getName(), field.getValue());
        }
        return params;
    }

    // --- Headers ---

    public String header(String name) {
        return raw.getHeaders().get(name);
    }

    public String contentType() {
        return raw.getHeaders().get("Content-Type");
    }

    // --- Body ---

    public String body() {
        if (cachedBody == null) {
            try {
                cachedBody = Content.Source.asString(raw, StandardCharsets.UTF_8);
            } catch (Exception e) {
                cachedBody = "";
            }
        }
        return cachedBody;
    }

    /**
     * Deserialize the JSON body into a typed object (record, POJO, etc).
     *   var user = request.body(CreateUserRequest.class);
     */
    public <T> T body(Class<T> type) {
        try {
            return Response.mapper().readValue(body(), type);
        } catch (Exception e) {
            throw new RuntimeException("Failed to deserialize body to " + type.getSimpleName(), e);
        }
    }

    // --- Metadata ---

    public String method() {
        return raw.getMethod();
    }

    public String path() {
        return raw.getHttpURI().getPath();
    }

    public String ip() {
        return Request.getRemoteAddr(raw);
    }

    public Request raw() {
        return raw;
    }
}