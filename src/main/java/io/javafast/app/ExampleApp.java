package io.javafast.app;

import io.javafast.annotation.HttpMethod;
import io.javafast.annotation.JavaFastRoute;
import io.javafast.http.JFRequest;
import io.javafast.http.Response;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public class ExampleApp {

    // ---- Example annotation-based controller ----

    static class ItemController {

        private final Map<Long, Map<String, Object>> items = new ConcurrentHashMap<>();
        private final AtomicLong idSeq = new AtomicLong(1);

        @JavaFastRoute(path = "/items", method = HttpMethod.GET)
        public Response listItems(JFRequest req) {
            int page = req.queryAsInt("page", 1);
            int size = req.queryAsInt("size", 10);

            var all = List.copyOf(items.values());
            int start = Math.min((page - 1) * size, all.size());
            int end = Math.min(start + size, all.size());

            return Response.ok().json(Map.of(
                    "data", all.subList(start, end),
                    "page", page,
                    "total", all.size()
            ));
        }

        @JavaFastRoute(path = "/items/{id}", method = HttpMethod.GET)
        public Response getItem(JFRequest req) {
            long id = req.pathVarAsLong("id");
            var item = items.get(id);
            if (item == null) {
                return Response.notFound().json(Map.of("error", "item not found"));
            }
            return Response.ok().json(item);
        }

        @JavaFastRoute(path = "/items", method = HttpMethod.POST)
        public Response createItem(JFRequest req) {
            long id = idSeq.getAndIncrement();
            var item = new ConcurrentHashMap<String, Object>();
            item.put("id", id);
            item.put("body", req.body());
            item.put("created_at", Instant.now().toString());
            items.put(id, item);
            return Response.created().json(item);
        }

        @JavaFastRoute(path = "/items/{id}", method = HttpMethod.DELETE)
        public Response deleteItem(JFRequest req) {
            long id = req.pathVarAsLong("id");
            var removed = items.remove(id);
            if (removed == null) {
                return Response.notFound().json(Map.of("error", "item not found"));
            }
            return Response.ok().json(Map.of("deleted", true, "id", id));
        }
    }

    // ---- Main ----

    public static void main(String[] args) {
        var app = new JavaFast();

        // Logging middleware
        app.use((req, next) -> {
            long start = System.currentTimeMillis();
            Response res = next.proceed(req);
            long ms = System.currentTimeMillis() - start;
            System.out.printf("%-6s %-30s -> %d (%dms)%n",
                    req.method(), req.path(), res.getStatusCode(), ms);
            return res;
        });

        // Lambda routes
        app.get("/", req ->
                Response.ok().json(Map.of(
                        "framework", "JavaFast",
                        "version", "0.1.0",
                        "engine", "Jetty 12 (direct, no servlets)",
                        "threads", Thread.currentThread().isVirtual() ? "virtual" : "platform"
                ))
        );

        app.get("/hello", req -> {
            String name = req.query("name", "World");
            return Response.ok().json(Map.of("message", "Hello, " + name + "!"));
        });

        app.get("/hello/{name}", req ->
                Response.ok().json(Map.of("message", "Hello, " + req.pathVar("name") + "!"))
        );

        app.get("/thread", req ->
                Response.ok().json(Map.of(
                        "thread", Thread.currentThread().toString(),
                        "virtual", Thread.currentThread().isVirtual()
                ))
        );

        // Annotation-based controller
        app.scan(new ItemController());

        // Start and block
        app.startAndWait(8080);
    }
}