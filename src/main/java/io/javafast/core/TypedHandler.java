package io.javafast.core;

import io.javafast.http.JFRequest;
import io.javafast.http.Response;

/**
 * A handler with typed request body and response body.
 * This gives the framework enough type info to generate OpenAPI schemas.
 *
 *   app.post("/users", CreateUser.class, User.class, (req, body) -> {
 *       var user = userService.create(body.name(), body.email());
 *       return Response.created().json(user);
 *   });
 */
@FunctionalInterface
public interface TypedHandler<Req, Res> {
    Response handle(JFRequest request, Req body);
}