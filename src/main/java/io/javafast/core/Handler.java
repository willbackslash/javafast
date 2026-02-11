package io.javafast.core;

import io.javafast.http.JFRequest;
import io.javafast.http.Response;

@FunctionalInterface
public interface Handler {
    Response handle(JFRequest request);
}