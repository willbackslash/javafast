package io.javafast.core;

import io.javafast.http.JFRequest;
import io.javafast.http.Response;

@FunctionalInterface
public interface Middleware {
    Response handle(JFRequest request, Next next);

    @FunctionalInterface
    interface Next {
        Response proceed(JFRequest request);
    }
}