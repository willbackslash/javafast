package io.javafast.di;

import io.javafast.http.JFRequest;

public class Provider<T> {

    private final Class<T> type;
    private final Scope scope;
    private final SimpleFactory<T> simpleFactory;
    private final RequestFactory<T> requestFactory;

    public Provider(Class<T> type, Scope scope, SimpleFactory<T> factory) {
        this.type = type;
        this.scope = scope;
        this.simpleFactory = factory;
        this.requestFactory = null;
    }

    public Provider(Class<T> type, RequestFactory<T> factory) {
        this.type = type;
        this.scope = Scope.REQUEST;
        this.simpleFactory = null;
        this.requestFactory = factory;
    }

    public Class<T> getType() { return type; }
    public Scope getScope() { return scope; }
    public SimpleFactory<T> getSimpleFactory() { return simpleFactory; }
    public RequestFactory<T> getRequestFactory() { return requestFactory; }

    @FunctionalInterface
    public interface SimpleFactory<T> {
        T create();
    }

    @FunctionalInterface
    public interface RequestFactory<T> {
        T create(JFRequest request);
    }
}
