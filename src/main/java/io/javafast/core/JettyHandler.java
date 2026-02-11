package io.javafast.core;

import io.javafast.http.JFRequest;
import io.javafast.http.Response;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.util.Callback;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Jetty 12 Handler that bridges incoming requests to JavaFast's RouteBuilder.
 * This single class replaces: Spring DispatcherServlet, ServletAdapter, AutoConfiguration.
 */
public class JettyHandler extends Handler.Abstract {

    private final RouteBuilder router;

    public JettyHandler(RouteBuilder router) {
        this.router = router;
    }

    @Override
    public boolean handle(Request request, org.eclipse.jetty.server.Response response, Callback callback) {
        try {
            // Wrap Jetty request into JavaFast request
            JFRequest jfRequest = new JFRequest(request, Map.of());

            // Dispatch through the router
            Response jfResponse = router.dispatch(jfRequest);

            // Write JavaFast response -> Jetty response
            response.setStatus(jfResponse.getStatusCode());
            response.getHeaders().put("Content-Type", jfResponse.getContentType());

            for (var entry : jfResponse.getHeaders().entrySet()) {
                response.getHeaders().put(entry.getKey(), entry.getValue());
            }

            String body = jfResponse.getBody();
            if (body != null && !body.isEmpty()) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                response.getHeaders().put(HttpHeader.CONTENT_LENGTH, bytes.length);
                response.write(true, ByteBuffer.wrap(bytes), callback);
            } else {
                response.write(true, null, callback);
            }

        } catch (Exception e) {
            try {
                response.setStatus(500);
                response.getHeaders().put("Content-Type", "application/json");
                byte[] err = ("{\"error\":\"" + e.getMessage() + "\"}").getBytes(StandardCharsets.UTF_8);
                response.write(true, ByteBuffer.wrap(err), callback);
            } catch (Exception fatal) {
                callback.failed(fatal);
            }
        }

        return true; // we handled the request
    }
}