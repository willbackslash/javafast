package io.javafast;

import io.javafast.annotation.HttpMethod;
import io.javafast.annotation.JavaFastRoute;
import io.javafast.app.JavaFast;
import io.javafast.http.JFRequest;
import io.javafast.http.Response;
import org.junit.jupiter.api.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests that boot a real JavaFast server and hit it with JDK HttpClient.
 */
class JavaFastIntegrationTest {

    static JavaFast app;
    static HttpClient client;
    static String base;

    // Test controller
    static class TestController {
        @JavaFastRoute(path = "/api/greet/{name}", method = HttpMethod.GET)
        public Response greet(JFRequest req) {
            return Response.ok().json(Map.of("greeting", "Hello, " + req.pathVar("name") + "!"));
        }

        @JavaFastRoute(path = "/api/echo", method = HttpMethod.POST)
        public Response echo(JFRequest req) {
            return Response.ok().json(Map.of("echo", req.body()));
        }
    }

    @BeforeAll
    static void startServer() {
        app = new JavaFast();

        // Lambda routes
        app.get("/", req -> Response.ok().json(Map.of("status", "ok")));
        app.get("/hello", req -> {
            String name = req.query("name", "World");
            return Response.ok().json(Map.of("message", "Hello, " + name + "!"));
        });
        app.get("/hello/{name}", req ->
                Response.ok().json(Map.of("message", "Hello, " + req.pathVar("name") + "!"))
        );
        app.get("/thread-info", req ->
                Response.ok().json(Map.of("virtual", Thread.currentThread().isVirtual()))
        );

        // Annotation controller
        app.scan(new TestController());

        // Start on random port (port 0)
        app.start(0);
        base = "http://localhost:" + app.port();
        client = HttpClient.newHttpClient();
    }

    @AfterAll
    static void stopServer() {
        if (app != null) app.stop();
    }

    // --- Tests ---

    @Test
    void rootRoute() throws Exception {
        var res = get("/");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("\"status\":\"ok\""));
    }

    @Test
    void queryParams() throws Exception {
        var res = get("/hello?name=JavaFast");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("Hello, JavaFast!"));
    }

    @Test
    void queryParamDefault() throws Exception {
        var res = get("/hello");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("Hello, World!"));
    }

    @Test
    void pathVariable() throws Exception {
        var res = get("/hello/Claude");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("Hello, Claude!"));
    }

    @Test
    void annotationRouteGet() throws Exception {
        var res = get("/api/greet/Developer");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("Hello, Developer!"));
    }

    @Test
    void annotationRoutePost() throws Exception {
        var res = post("/api/echo", "test payload");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("test payload"));
    }

    @Test
    void notFound() throws Exception {
        var res = get("/does/not/exist");
        assertEquals(404, res.statusCode());
        assertTrue(res.body().contains("not found"));
    }

    @Test
    void virtualThreads() throws Exception {
        var res = get("/thread-info");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("\"virtual\":true"));
    }

    @Test
    void jsonContentType() throws Exception {
        var res = getRaw("/");
        assertEquals("application/json", res.headers().firstValue("Content-Type").orElse(""));
    }

    // --- Helpers ---

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create(base + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> getRaw(String path) throws Exception {
        return get(path);
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create(base + path))
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .header("Content-Type", "application/json")
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }
}