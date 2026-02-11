package io.javafast.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.util.HashMap;
import java.util.Map;

/**
 * Fluent response builder with automatic JSON serialization.
 *
 *   return Response.ok().json(myObject);
 *   return Response.created().json(Map.of("id", 1));
 *   return Response.notFound().json(Map.of("error", "not found"));
 */
public class Response {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private int statusCode = 200;
    private final Map<String, String> headers = new HashMap<>();
    private String body = "";
    private String contentType = "text/plain";

    private Response() {}

    // --- Factory Methods ---

    public static Response ok()           { return new Response().status(200); }
    public static Response created()      { return new Response().status(201); }
    public static Response noContent()    { return new Response().status(204); }
    public static Response badRequest()   { return new Response().status(400); }
    public static Response unauthorized() { return new Response().status(401); }
    public static Response forbidden()    { return new Response().status(403); }
    public static Response notFound()     { return new Response().status(404); }
    public static Response error()        { return new Response().status(500); }

    public static Response status(int code) {
        Response r = new Response();
        r.statusCode = code;
        return r;
    }

    // --- Builder Methods ---

    public Response header(String name, String value) {
        this.headers.put(name, value);
        return this;
    }

    public Response body(String body) {
        this.body = body;
        this.contentType = "text/plain";
        return this;
    }

    public Response html(String html) {
        this.body = html;
        this.contentType = "text/html";
        return this;
    }

    public Response json(Object data) {
        try {
            this.body = MAPPER.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            this.body = "{\"error\":\"serialization failed\"}";
            this.statusCode = 500;
        }
        this.contentType = "application/json";
        return this;
    }

    // --- Getters (framework internals) ---

    public int getStatusCode()          { return statusCode; }
    public Map<String, String> getHeaders() { return headers; }
    public String getBody()             { return body; }
    public String getContentType()      { return contentType; }

    // --- Static JSON mapper access for body deserialization ---

    public static ObjectMapper mapper() { return MAPPER; }
}