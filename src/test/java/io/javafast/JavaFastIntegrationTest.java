package io.javafast;

import io.javafast.annotation.HttpMethod;
import io.javafast.annotation.Inject;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests that boot a real JavaFast server and hit it with JDK HttpClient.
 */
class JavaFastIntegrationTest {

    static JavaFast app;
    static HttpClient client;
    static String base;

    // Test controller (backward compat — manual instance, no DI)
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

    // DI test: singleton dependency
    record Greeting(String template) {}

    // DI test: request-scoped dependency
    record RequestInfo(String path) {}

    // DI test: controller with constructor injection + @Inject method params
    static class DiController {
        private final Greeting greeting;

        public DiController(Greeting greeting) {
            this.greeting = greeting;
        }

        @JavaFastRoute(path = "/di/hello/{name}", method = HttpMethod.GET)
        public Response hello(JFRequest req, @Inject RequestInfo info) {
            String name = req.pathVar("name");
            return Response.ok().json(Map.of(
                    "message", greeting.template().replace("{}", name),
                    "requestPath", info.path()
            ));
        }

        @JavaFastRoute(path = "/di/greeting", method = HttpMethod.GET)
        public Response getGreeting() {
            return Response.ok().json(Map.of("template", greeting.template()));
        }
    }

    // DI test: counter to verify singleton is shared
    static class CounterController {
        private final AtomicInteger counter;

        public CounterController(AtomicInteger counter) {
            this.counter = counter;
        }

        @JavaFastRoute(path = "/di/count", method = HttpMethod.GET)
        public Response count(JFRequest req) {
            return Response.ok().json(Map.of("count", counter.incrementAndGet()));
        }
    }

    // Prefix test: controller with routes that will be prefixed
    static class AdminController {
        @JavaFastRoute(path = "/users", method = HttpMethod.GET)
        public Response listUsers(JFRequest req) {
            return Response.ok().json(Map.of("scope", "admin", "action", "list-users"));
        }

        @JavaFastRoute(path = "/stats", method = HttpMethod.GET)
        public Response stats(JFRequest req) {
            return Response.ok().json(Map.of("scope", "admin", "action", "stats"));
        }
    }

    @BeforeAll
    static void startServer() {
        app = new JavaFast();

        // Register dependencies
        app.provide(Greeting.class, () -> new Greeting("Hello, {}!"));
        app.providePerRequest(RequestInfo.class, req -> new RequestInfo(req.path()));
        app.provide(AtomicInteger.class, AtomicInteger::new);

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

        // Annotation controller (backward compat — manual instance)
        app.scan(new TestController());

        // DI controllers (class-based — framework instantiates with constructor injection)
        app.scan(DiController.class, CounterController.class);

        // Prefix-scanned controller
        app.scan("/admin", new AdminController());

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
    void prefixRouteHitsWithPrefix() throws Exception {
        var res = get("/admin/users");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("admin"));
        assertTrue(res.body().contains("list-users"));
    }

    @Test
    void prefixRouteSecondEndpoint() throws Exception {
        var res = get("/admin/stats");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("admin"));
        assertTrue(res.body().contains("stats"));
    }

    @Test
    void prefixRouteWithoutPrefixReturns404() throws Exception {
        var res = get("/users");
        assertEquals(404, res.statusCode());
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

    // --- DI Tests ---

    @Test
    void constructorInjection() throws Exception {
        var res = get("/di/greeting");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("Hello, {}!"));
    }

    @Test
    void methodInjectionWithRequest() throws Exception {
        var res = get("/di/hello/FastAPI");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("Hello, FastAPI!"));
        assertTrue(res.body().contains("/di/hello/FastAPI"));
    }

    @Test
    void singletonSharedAcrossRequests() throws Exception {
        var res1 = get("/di/count");
        assertEquals(200, res1.statusCode());
        assertTrue(res1.body().contains("\"count\":1"));

        var res2 = get("/di/count");
        assertEquals(200, res2.statusCode());
        assertTrue(res2.body().contains("\"count\":2"));
    }

    @Test
    void requestScopedIsPerRequest() throws Exception {
        var res1 = get("/di/hello/A");
        assertTrue(res1.body().contains("/di/hello/A"));

        var res2 = get("/di/hello/B");
        assertTrue(res2.body().contains("/di/hello/B"));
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