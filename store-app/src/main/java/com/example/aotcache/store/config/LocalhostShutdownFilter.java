package com.example.aotcache.store.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ensures /actuator/shutdown is strictly restricted to loopback/localhost requests,
 * keeping graceful standalone process shutdown safe by default.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LocalhostShutdownFilter extends OncePerRequestFilter {

    private static final String SHUTDOWN_PATH = "/actuator/shutdown";

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String requestUri = request.getRequestURI();
        String contextPath = request.getContextPath();
        String path = (contextPath != null && !contextPath.isEmpty() && requestUri.startsWith(contextPath))
                ? requestUri.substring(contextPath.length())
                : requestUri;

        if (SHUTDOWN_PATH.equals(path) && !isLoopbackAddress(request.getRemoteAddr())) {
            response.sendError(HttpStatus.FORBIDDEN.value(), "Actuator shutdown is restricted to localhost");
            return;
        }
        filterChain.doFilter(request, response);
    }

    static boolean isLoopbackAddress(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return false;
        }
        String normalized = remoteAddr.trim();
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if ("127.0.0.1".equals(normalized) || "::1".equals(normalized) || "0:0:0:0:0:0:0:1".equals(normalized)) {
            return true;
        }
        try {
            return InetAddress.getByName(normalized).isLoopbackAddress();
        } catch (UnknownHostException ex) {
            return false;
        }
    }
}
