package io.javafast.core;

import io.javafast.annotation.HttpMethod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A single route: path pattern + HTTP method + handler.
 * Supports path variables like /users/{id}/posts/{postId}.
 */
public class Route {

    private final String pathPattern;
    private final HttpMethod method;
    private final Handler handler;
    private final Pattern compiledPattern;
    private final List<String> variableNames;
    private final Class<?> requestType;
    private final Class<?> responseType;

    public Route(String pathPattern, HttpMethod method, Handler handler) {
        this(pathPattern, method, handler, null, null);
    }

    public Route(String pathPattern, HttpMethod method, Handler handler,
                 Class<?> requestType, Class<?> responseType) {
        this.pathPattern = normalizePath(pathPattern);
        this.method = method;
        this.handler = handler;
        this.requestType = requestType;
        this.responseType = responseType;
        this.variableNames = new ArrayList<>();
        this.compiledPattern = compilePattern(this.pathPattern);
    }

    /**
     * Match request path + method against this route.
     * Returns extracted path variables if matched, null otherwise.
     */
    public Map<String, String> match(String requestPath, HttpMethod requestMethod) {
        if (this.method != requestMethod) return null;

        String normalized = normalizePath(requestPath);
        Matcher matcher = compiledPattern.matcher(normalized);
        if (!matcher.matches()) return null;

        Map<String, String> vars = new HashMap<>();
        for (int i = 0; i < variableNames.size(); i++) {
            vars.put(variableNames.get(i), matcher.group(i + 1));
        }
        return vars;
    }

    public Handler getHandler()       { return handler; }
    public String getPathPattern()    { return pathPattern; }
    public HttpMethod getMethod()     { return method; }
    public Class<?> getRequestType()  { return requestType; }
    public Class<?> getResponseType() { return responseType; }

    private Pattern compilePattern(String path) {
        StringBuilder regex = new StringBuilder("^");
        String[] segments = path.split("/");

        for (String segment : segments) {
            if (segment.isEmpty()) continue;
            regex.append("/");
            if (segment.startsWith("{") && segment.endsWith("}")) {
                variableNames.add(segment.substring(1, segment.length() - 1));
                regex.append("([^/]+)");
            } else {
                regex.append(Pattern.quote(segment));
            }
        }

        if (regex.length() == 1) regex.append("/");
        regex.append("$");
        return Pattern.compile(regex.toString());
    }

    private String normalizePath(String path) {
        if (path == null || path.isEmpty()) return "/";
        if (!path.startsWith("/")) path = "/" + path;
        if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        return path;
    }

    @Override
    public String toString() {
        return method + " " + pathPattern;
    }
}