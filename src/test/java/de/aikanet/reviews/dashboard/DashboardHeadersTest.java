package de.aikanet.reviews.dashboard;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DashboardHeadersTest {

    @Test
    void checksRawHostAndAddsReadOnlyPageHeaders() throws Exception {
        var allowed = filter(List.of("LOCALHOST:8080"));
        assertTrue(allowed.forwarded);
        assertEquals("no-store", allowed.headers.get("Cache-Control"));
        assertEquals("nosniff", allowed.headers.get("X-Content-Type-Options"));
        assertTrue(allowed.headers.get("Content-Security-Policy").contains("frame-ancestors 'none'"));

        for (var hosts : List.of(List.of("example.invalid:8080"), List.of("localhost:8081"),
                List.of("localhost:8080", "example.invalid:8080"), List.<String>of())) {
            var rejected = filter(hosts);
            assertEquals(400, rejected.status);
            assertFalse(rejected.forwarded);
        }
    }

    private static FilterResult filter(List<String> hosts) throws Exception {
        var result = new FilterResult();
        var request = servletProxy(HttpServletRequest.class, (_, _, _) -> Collections.enumeration(hosts));
        var response = servletProxy(HttpServletResponse.class, (_, method, args) -> {
            if (method.getName().equals("setStatus")) {
                result.status = (int) args[0];
            } else {
                result.headers.put((String) args[0], (String) args[1]);
            }
            return null;
        });
        FilterChain chain = (_, _) -> result.forwarded = true;
        new DashboardHeaders().doFilterInternal(request, response, chain);
        return result;
    }

    private static <T> T servletProxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static final class FilterResult {
        private final Map<String, String> headers = new HashMap<>();
        private int status;
        private boolean forwarded;
    }
}
