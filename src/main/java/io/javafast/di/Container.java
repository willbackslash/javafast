package io.javafast.di;

import io.javafast.http.JFRequest;

import java.lang.reflect.Constructor;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class Container {

    private final Map<Class<?>, Provider<?>> providers = new ConcurrentHashMap<>();
    private final Map<Class<?>, Object> singletons = new ConcurrentHashMap<>();

    public <T> void register(Class<T> type, Provider<T> provider) {
        providers.put(type, provider);
    }

    public <T> void singleton(Class<T> type, Provider.SimpleFactory<T> factory) {
        register(type, new Provider<>(type, Scope.SINGLETON, factory));
    }

    public <T> void requestScoped(Class<T> type, Provider.RequestFactory<T> factory) {
        register(type, new Provider<>(type, factory));
    }

    @SuppressWarnings("unchecked")
    public <T> T resolve(Class<T> type, JFRequest request, Map<Class<?>, Object> requestCache) {
        if (type == JFRequest.class) {
            return (T) request;
        }

        Provider<?> provider = providers.get(type);
        if (provider == null) {
            throw new IllegalStateException("No provider registered for " + type.getName());
        }

        if (provider.getScope() == Scope.SINGLETON) {
            return (T) singletons.computeIfAbsent(type, k -> createInstance(provider, null));
        } else {
            return (T) requestCache.computeIfAbsent(type, k -> createInstance(provider, request));
        }
    }

    @SuppressWarnings("unchecked")
    public <T> T resolveSingleton(Class<T> type) {
        Provider<?> provider = providers.get(type);
        if (provider == null) {
            throw new IllegalStateException("No provider registered for " + type.getName());
        }
        if (provider.getScope() == Scope.REQUEST) {
            throw new IllegalStateException(
                    "Cannot inject request-scoped dependency " + type.getName() + " into constructor. " +
                    "Use @Inject on a method parameter instead.");
        }
        return (T) singletons.computeIfAbsent(type, k -> createInstance(provider, null));
    }

    @SuppressWarnings("unchecked")
    public <T> T instantiate(Class<T> clazz) {
        Constructor<?>[] ctors = clazz.getDeclaredConstructors();
        if (ctors.length == 0) {
            throw new RuntimeException("No constructors found for " + clazz.getName());
        }

        // If there's a no-arg constructor and no providers needed, use it
        // Otherwise pick the constructor with the most parameters
        Constructor<?> chosen = ctors[0];
        for (Constructor<?> c : ctors) {
            if (c.getParameterCount() > chosen.getParameterCount()) {
                chosen = c;
            }
        }
        chosen.setAccessible(true);

        Class<?>[] paramTypes = chosen.getParameterTypes();
        Object[] args = new Object[paramTypes.length];
        for (int i = 0; i < paramTypes.length; i++) {
            args[i] = resolveSingleton(paramTypes[i]);
        }

        try {
            return (T) chosen.newInstance(args);
        } catch (Exception e) {
            throw new RuntimeException("Failed to instantiate " + clazz.getName(), e);
        }
    }

    public boolean hasProvider(Class<?> type) {
        return providers.containsKey(type);
    }

    private Object createInstance(Provider<?> provider, JFRequest request) {
        if (provider.getRequestFactory() != null) {
            return provider.getRequestFactory().create(request);
        }
        return provider.getSimpleFactory().create();
    }
}
