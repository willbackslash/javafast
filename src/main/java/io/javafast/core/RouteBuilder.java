package io.javafast.core;

import io.javafast.annotation.HttpMethod;
import io.javafast.annotation.JavaFastRoute;
import io.javafast.http.JFRequest;
import io.javafast.http.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class RouteBuilder {

    private static final Logger log = LoggerFactory.getLogger(RouteBuilder.class);

    private final List<Route> routes = new ArrayList<>();
    private final List<Middleware> middlewares = new ArrayList<>();

    // --- Programmatic Registration ---

    public RouteBuilder get(String path, Handler handler)    { return addRoute(path, HttpMethod.GET, handler); }
    public RouteBuilder post(String path, Handler handler)   { return addRoute(path, HttpMethod.POST, handler); }
    public RouteBuilder put(String path, Handler handler)    { return addRoute(path, HttpMethod.PUT, handler); }
    public RouteBuilder delete(String path, Handler handler) { return addRoute(path, HttpMethod.DELETE, handler); }
    public RouteBuilder patch(String path, Handler handler)  { return addRoute(path, HttpMethod.PATCH, handler); }

    public RouteBuilder route(String path, HttpMethod method, Handler handler) {
        return addRoute(path, method, handler);
    }

    // --- Middleware ---

    public RouteBuilder use(Middleware middleware) {
        middlewares.add(middleware);
        return this;
    }

    // --- Annotation Scanning ---

    public RouteBuilder scan(Object controller) {
        Class<?> clazz = controller.getClass();
        for (Method method : clazz.getDeclaredMethods()) {
            JavaFastRoute ann = method.getAnnotation(JavaFastRoute.class);
            if (ann == null) continue;

            method.setAccessible(true);

            if (method.getParameterCount() != 1 || method.getParameterTypes()[0] != JFRequest.class) {
                log.warn("Skipping {}.{}: must accept a single JFRequest parameter",
                        clazz.getSimpleName(), method.getName());
                continue;
            }
            if (method.getReturnType() != Response.class) {
                log.warn("Skipping {}.{}: must return Response",
                        clazz.getSimpleName(), method.getName());
                continue;
            }

            Handler handler = request -> {
                try {
                    return (Response) method.invoke(controller, request);
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    log.error("Handler error: {} {}", ann.method(), ann.path(), cause);
                    return Response.error().json(Map.of(
                            "error", "internal server error",
                            "message", cause.getMessage() != null ? cause.getMessage() : "unknown"
                    ));
                }
            };

            addRoute(ann.path(), ann.method(), handler);
            log.info("  scanned {}.{}() -> {} {}", clazz.getSimpleName(), method.getName(), ann.method(), ann.path());
        }
        return this;
    }

    // --- Dispatch ---

    public Response dispatch(JFRequest request) {
        HttpMethod httpMethod;
        try {
            httpMethod = HttpMethod.valueOf(request.method().toUpperCase());
        } catch (IllegalArgumentException e) {
            return Response.badRequest().json(Map.of("error", "unsupported method: " + request.method()));
        }

        for (Route route : routes) {
            Map<String, String> pathVars = route.match(request.path(), httpMethod);
            if (pathVars != null) {
                JFRequest enriched = new JFRequest(request.raw(), pathVars);
                Handler finalHandler = route.getHandler();
                Middleware.Next chain = buildChain(0, finalHandler);
                return chain.proceed(enriched);
            }
        }

        return Response.notFound().json(Map.of(
                "error", "not found",
                "path", request.path(),
                "method", request.method()
        ));
    }

    private RouteBuilder addRoute(String path, HttpMethod method, Handler handler) {
        routes.add(new Route(path, method, handler));
        return this;
    }

    private Middleware.Next buildChain(int index, Handler finalHandler) {
        if (index >= middlewares.size()) {
            return finalHandler::handle;
        }
        Middleware current = middlewares.get(index);
        return req -> current.handle(req, buildChain(index + 1, finalHandler));
    }

    public List<Route> getRoutes() { return List.copyOf(routes); }
}