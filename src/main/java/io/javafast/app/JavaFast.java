package io.javafast.app;

import io.javafast.annotation.HttpMethod;
import io.javafast.core.*;
import io.javafast.core.Handler;
import io.javafast.core.JettyHandler;
import io.javafast.core.RouteBuilder;
import io.javafast.di.Container;
import io.javafast.di.Provider;
import io.javafast.di.Scope;
import io.javafast.http.Response;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;

/**
 * JavaFast application entry point.
 *
 *   var app = new JavaFast();
 *   app.get("/", req -> Response.ok().json(Map.of("message", "Hello!")));
 *   app.start(8080);
 */
public class JavaFast {

    private static final Logger log = LoggerFactory.getLogger(JavaFast.class);

    private boolean docsEnabled = true;
    private String docsTitle = "JavaFast API";
    private String docsVersion = "0.1.0";
    private final RouteBuilder router = new RouteBuilder();
    private final Container container = new Container();
    private Server server;
    private boolean useVirtualThreads = true;

    // --- Route Registration ---

    public JavaFast get(String path, Handler handler)    { router.get(path, handler); return this; }
    public JavaFast post(String path, Handler handler)   { router.post(path, handler); return this; }
    public JavaFast put(String path, Handler handler)    { router.put(path, handler); return this; }
    public JavaFast delete(String path, Handler handler) { router.delete(path, handler); return this; }
    public JavaFast patch(String path, Handler handler)  { router.patch(path, handler); return this; }

    // --- Typed Route Registration (enables OpenAPI schema generation) ---

    public <Req, Res> JavaFast post(String path, Class<Req> reqType, Class<Res> resType, TypedHandler<Req, Res> handler) {
        router.post(path, reqType, resType, handler); return this;
    }
    public <Req, Res> JavaFast put(String path, Class<Req> reqType, Class<Res> resType, TypedHandler<Req, Res> handler) {
        router.put(path, reqType, resType, handler); return this;
    }
    public <Req, Res> JavaFast patch(String path, Class<Req> reqType, Class<Res> resType, TypedHandler<Req, Res> handler) {
        router.patch(path, reqType, resType, handler); return this;
    }
    public <Res> JavaFast get(String path, Class<Res> resType, Handler handler) {
        router.get(path, resType, handler); return this;
    }
    public <Res> JavaFast delete(String path, Class<Res> resType, Handler handler) {
        router.delete(path, resType, handler); return this;
    }

    public JavaFast route(String path, HttpMethod method, Handler handler) {
        router.route(path, method, handler);
        return this;
    }

    // --- Middleware ---

    public JavaFast use(Middleware middleware) {
        router.use(middleware);
        return this;
    }

    // --- Dependency Injection ---

    public <T> JavaFast provide(Class<T> type, Provider.SimpleFactory<T> factory) {
        container.singleton(type, factory);
        return this;
    }

    public <T> JavaFast provide(Class<T> type, Scope scope, Provider.SimpleFactory<T> factory) {
        container.register(type, new Provider<>(type, scope, factory));
        return this;
    }

    public <T> JavaFast providePerRequest(Class<T> type, Provider.RequestFactory<T> factory) {
        container.requestScoped(type, factory);
        return this;
    }

    public Container container() { return container; }

    // --- Controller Scanning ---

    public JavaFast scan(Object... controllers) {
        return scan("", controllers);
    }

    public JavaFast scan(String prefix, Object... controllers) {
        for (Object c : controllers) {
            router.scan(c, container, prefix);
        }
        return this;
    }

    public JavaFast scan(Class<?>... controllerClasses) {
        return scan("", controllerClasses);
    }

    public JavaFast scan(String prefix, Class<?>... controllerClasses) {
        for (Class<?> clazz : controllerClasses) {
            Object instance = container.instantiate(clazz);
            router.scan(instance, container, prefix);
        }
        return this;
    }

    // --- Configuration ---

    public JavaFast virtualThreads(boolean enabled) {
        this.useVirtualThreads = enabled;
        return this;
    }

    public JavaFast docs(String title, String version) {
        this.docsTitle = title;
        this.docsVersion = version;
        this.docsEnabled = true;
        return this;
    }

    public JavaFast docs(boolean enabled) {
        this.docsEnabled = enabled;
        return this;
    }

    // --- Lifecycle ---

    public JavaFast start(int port) {
        try {
            QueuedThreadPool threadPool = new QueuedThreadPool();
            threadPool.setName("javafast");

            if (useVirtualThreads) {
                threadPool.setVirtualThreadsExecutor(
                        Executors.newVirtualThreadPerTaskExecutor()
                );
                log.info("Virtual threads enabled");
            }

            server = new Server(threadPool);

            ServerConnector connector = new ServerConnector(server);
            connector.setPort(port);
            server.addConnector(connector);

            server.setHandler(new JettyHandler(router));

            // Register OpenAPI + docs endpoints
            if (docsEnabled) {
                var generator = new OpenApiGenerator(docsTitle, docsVersion);

                router.get("/openapi.json", req -> {
                    var spec = generator.generate(router.getRoutes());
                    return Response.ok().json(spec);
                });

                router.get("/docs", req -> Response.ok().html(SCALAR_HTML));
            }

            server.start();

            log.info("===========================================");
            log.info("  JavaFast v0.1.0 started on port {}", port);
            log.info("  Virtual threads: {}", useVirtualThreads);
            log.info("  Routes:");
            for (var route : router.getRoutes()) {
                log.info("    {} {}", route.getMethod(), route.getPathPattern());
            }
            log.info("===========================================");

            return this;

        } catch (Exception e) {
            throw new RuntimeException("Failed to start JavaFast", e);
        }
    }

    public void stop() {
        if (server != null) {
            try {
                server.stop();
                log.info("JavaFast stopped");
            } catch (Exception e) {
                throw new RuntimeException("Failed to stop JavaFast", e);
            }
        }
    }

    /**
     * Start and block until the server shuts down.
     */
    public void startAndWait(int port) {
        start(port);
        try {
            server.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stop();
        }
    }

    public int port() {
        if (server != null) {
            return ((ServerConnector) server.getConnectors()[0]).getLocalPort();
        }
        return -1;
    }

    public RouteBuilder router() {
        return router;
    }


    private static final String SCALAR_HTML = """
            <!DOCTYPE html>
            <html>
            <head>
                <title>API Docs</title>
                <meta charset="utf-8"/>
                <meta name="viewport" content="width=device-width, initial-scale=1"/>
            </head>
            <body>
                <script id="api-reference" data-url="/openapi.json"></script>
                <script src="https://cdn.jsdelivr.net/npm/@scalar/api-reference"></script>
            </body>
            </html>
            """;
}