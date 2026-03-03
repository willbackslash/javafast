package io.javafast.core;

import io.javafast.annotation.HttpMethod;
import io.javafast.annotation.Inject;
import io.javafast.annotation.JavaFastRoute;
import io.javafast.di.Container;
import io.javafast.http.JFRequest;
import io.javafast.http.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class RouteBuilder {

    private static final Logger log = LoggerFactory.getLogger(RouteBuilder.class);

    private final List<Route> routes = new ArrayList<>();
    private final List<Middleware> middlewares = new ArrayList<>();

    // --- Programmatic Registration ---

    public RouteBuilder get(String path, Handler handler)    { return addRoute(path, HttpMethod.GET, handler, null, null); }
    public RouteBuilder post(String path, Handler handler)   { return addRoute(path, HttpMethod.POST, handler, null, null); }
    public RouteBuilder put(String path, Handler handler)    { return addRoute(path, HttpMethod.PUT, handler, null, null); }
    public RouteBuilder delete(String path, Handler handler) { return addRoute(path, HttpMethod.DELETE, handler, null, null); }
    public RouteBuilder patch(String path, Handler handler)  { return addRoute(path, HttpMethod.PATCH, handler, null, null); }

    public RouteBuilder route(String path, HttpMethod method, Handler handler) {
        return addRoute(path, method, handler, null, null);
    }

    // --- Typed Route Registration (enables OpenAPI) ---

    public <Req, Res> RouteBuilder post(String path, Class<Req> reqType, Class<Res> resType, TypedHandler<Req, Res> handler) {
        return addTypedRoute(path, HttpMethod.POST, reqType, resType, handler);
    }

    public <Req, Res> RouteBuilder put(String path, Class<Req> reqType, Class<Res> resType, TypedHandler<Req, Res> handler) {
        return addTypedRoute(path, HttpMethod.PUT, reqType, resType, handler);
    }

    public <Req, Res> RouteBuilder patch(String path, Class<Req> reqType, Class<Res> resType, TypedHandler<Req, Res> handler) {
        return addTypedRoute(path, HttpMethod.PATCH, reqType, resType, handler);
    }

    /** GET/DELETE with typed response only (no request body) */
    public <Res> RouteBuilder get(String path, Class<Res> resType, Handler handler) {
        return addRoute(path, HttpMethod.GET, handler, null, resType);
    }

    public <Res> RouteBuilder delete(String path, Class<Res> resType, Handler handler) {
        return addRoute(path, HttpMethod.DELETE, handler, null, resType);
    }

    // --- Middleware ---

    public RouteBuilder use(Middleware middleware) {
        middlewares.add(middleware);
        return this;
    }

    // --- Annotation Scanning ---

    public RouteBuilder scan(Object controller) {
        return scan(controller, new Container(), "");
    }

    public RouteBuilder scan(Object controller, Container container) {
        return scan(controller, container, "");
    }

    public RouteBuilder scan(Object controller, Container container, String prefix) {
        Class<?> clazz = controller.getClass();
        for (Method method : clazz.getDeclaredMethods()) {
            JavaFastRoute ann = method.getAnnotation(JavaFastRoute.class);
            if (ann == null) continue;

            method.setAccessible(true);

            Class<?> returnType = method.getReturnType();
            if (returnType == void.class || returnType == Void.class) {
                log.warn("Skipping {}.{}: must have a return type",
                        clazz.getSimpleName(), method.getName());
                continue;
            }

            Parameter[] params = method.getParameters();

            // Categorize parameters: find the body param index (if any)
            int bodyParamIndex = -1;
            Class<?> reqType = null;
            boolean valid = true;

            for (int i = 0; i < params.length; i++) {
                if (params[i].getType() == JFRequest.class) {
                    // JFRequest param — will be filled with the request
                } else if (params[i].isAnnotationPresent(Inject.class)) {
                    // @Inject param — will be resolved from container
                } else {
                    // Treat as request body
                    if (bodyParamIndex != -1) {
                        log.warn("Skipping {}.{}: multiple body parameters",
                                clazz.getSimpleName(), method.getName());
                        valid = false;
                        break;
                    }
                    bodyParamIndex = i;
                    reqType = params[i].getType();
                }
            }
            if (!valid) continue;

            final int finalBodyIdx = bodyParamIndex;
            final Class<?> bodyType = reqType;
            Class<?> resType = returnType != Response.class ? returnType : null;

            Handler handler = request -> {
                try {
                    Map<Class<?>, Object> requestCache = new HashMap<>();
                    Object[] args = new Object[params.length];

                    for (int i = 0; i < params.length; i++) {
                        if (params[i].getType() == JFRequest.class) {
                            args[i] = request;
                        } else if (params[i].isAnnotationPresent(Inject.class)) {
                            args[i] = container.resolve(params[i].getType(), request, requestCache);
                        } else if (i == finalBodyIdx) {
                            args[i] = request.body(bodyType);
                        }
                    }

                    Object result = method.invoke(controller, args);
                    if (result instanceof Response r) return r;
                    return Response.ok().json(result);
                } catch (RuntimeException e) {
                    if (e.getMessage() != null && e.getMessage().startsWith("Failed to deserialize")) {
                        return Response.badRequest().json(Map.of(
                                "error", "invalid request body",
                                "expected", bodyType != null ? bodyType.getSimpleName() : "unknown",
                                "details", e.getCause() != null ? e.getCause().getMessage() : e.getMessage()
                        ));
                    }
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    log.error("Handler error: {} {}", ann.method(), ann.path(), cause);
                    return Response.error().json(Map.of(
                            "error", "internal server error",
                            "message", cause.getMessage() != null ? cause.getMessage() : "unknown"
                    ));
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    log.error("Handler error: {} {}", ann.method(), ann.path(), cause);
                    return Response.error().json(Map.of(
                            "error", "internal server error",
                            "message", cause.getMessage() != null ? cause.getMessage() : "unknown"
                    ));
                }
            };

            String fullPath = prefix.isEmpty() ? ann.path() : prefix + ann.path();
            addRoute(fullPath, ann.method(), handler, reqType, resType);
            log.info("  scanned {}.{}() -> {} {}", clazz.getSimpleName(), method.getName(), ann.method(), fullPath);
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

    private RouteBuilder addRoute(String path, HttpMethod method, Handler handler,
                                  Class<?> reqType, Class<?> resType) {
        routes.add(new Route(path, method, handler, reqType, resType));
        return this;
    }

    private <Req, Res> RouteBuilder addTypedRoute(String path, HttpMethod method,
                                                  Class<Req> reqType, Class<Res> resType,
                                                  TypedHandler<Req, Res> handler) {
        Handler wrapped = request -> {
            try {
                Req body = request.body(reqType);
                return handler.handle(request, body);
            } catch (RuntimeException e) {
                if (e.getMessage() != null && e.getMessage().startsWith("Failed to deserialize")) {
                    return Response.badRequest().json(Map.of(
                            "error", "invalid request body",
                            "expected", reqType.getSimpleName(),
                            "details", e.getCause() != null ? e.getCause().getMessage() : e.getMessage()
                    ));
                }
                throw e;
            }
        };
        return addRoute(path, method, wrapped, reqType, resType);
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