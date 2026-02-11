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
        Class<?> clazz = controller.getClass();
        for (Method method : clazz.getDeclaredMethods()) {
            JavaFastRoute ann = method.getAnnotation(JavaFastRoute.class);
            if (ann == null) continue;

            method.setAccessible(true);

            int paramCount = method.getParameterCount();
            if (paramCount > 1) {
                log.warn("Skipping {}.{}: must accept zero or one parameter",
                        clazz.getSimpleName(), method.getName());
                continue;
            }

            Class<?> returnType = method.getReturnType();
            if (returnType == void.class || returnType == Void.class) {
                log.warn("Skipping {}.{}: must have a return type",
                        clazz.getSimpleName(), method.getName());
                continue;
            }

            Class<?> paramType = paramCount == 1 ? method.getParameterTypes()[0] : null;
            boolean isRawHandler = paramType == JFRequest.class && returnType == Response.class;
            boolean isTypedParam = paramType != null && paramType != JFRequest.class;

            Handler handler;
            Class<?> reqType = null;
            Class<?> resType = null;

            if (isRawHandler) {
                // (JFRequest) -> Response
                handler = request -> {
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
            } else if (isTypedParam) {
                // (CustomReq) -> CustomRes or (CustomReq) -> Response
                reqType = paramType;
                resType = returnType != Response.class ? returnType : null;
                handler = request -> {
                    try {
                        Object body = request.body(paramType);
                        Object result = method.invoke(controller, body);
                        if (result instanceof Response r) return r;
                        return Response.ok().json(result);
                    } catch (RuntimeException e) {
                        if (e.getMessage() != null && e.getMessage().startsWith("Failed to deserialize")) {
                            return Response.badRequest().json(Map.of(
                                    "error", "invalid request body",
                                    "expected", paramType.getSimpleName(),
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
            } else {
                // () -> CustomRes or (JFRequest) -> CustomRes
                resType = returnType != Response.class ? returnType : null;
                handler = request -> {
                    try {
                        Object result = paramType == null
                                ? method.invoke(controller)
                                : method.invoke(controller, request);
                        if (result instanceof Response r) return r;
                        return Response.ok().json(result);
                    } catch (Exception e) {
                        Throwable cause = e.getCause() != null ? e.getCause() : e;
                        log.error("Handler error: {} {}", ann.method(), ann.path(), cause);
                        return Response.error().json(Map.of(
                                "error", "internal server error",
                                "message", cause.getMessage() != null ? cause.getMessage() : "unknown"
                        ));
                    }
                };
            }

            addRoute(ann.path(), ann.method(), handler, reqType, resType);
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