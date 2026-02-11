package io.javafast.app;

import io.javafast.annotation.HttpMethod;
import io.javafast.core.*;
import io.javafast.core.Handler;
import io.javafast.core.JettyHandler;
import io.javafast.core.RouteBuilder;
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

    private final RouteBuilder router = new RouteBuilder();
    private Server server;
    private boolean useVirtualThreads = true;

    // --- Route Registration ---

    public JavaFast get(String path, Handler handler)    { router.get(path, handler); return this; }
    public JavaFast post(String path, Handler handler)   { router.post(path, handler); return this; }
    public JavaFast put(String path, Handler handler)    { router.put(path, handler); return this; }
    public JavaFast delete(String path, Handler handler) { router.delete(path, handler); return this; }
    public JavaFast patch(String path, Handler handler)  { router.patch(path, handler); return this; }

    public JavaFast route(String path, HttpMethod method, Handler handler) {
        router.route(path, method, handler);
        return this;
    }

    // --- Middleware ---

    public JavaFast use(Middleware middleware) {
        router.use(middleware);
        return this;
    }

    // --- Controller Scanning ---

    public JavaFast scan(Object... controllers) {
        for (Object c : controllers) {
            router.scan(c);
        }
        return this;
    }

    // --- Configuration ---

    public JavaFast virtualThreads(boolean enabled) {
        this.useVirtualThreads = enabled;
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
}