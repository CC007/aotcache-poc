package com.example.aotcache.store.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class LocalhostShutdownFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith("/actuator/shutdown");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!isLoopbackAddress(request.getRemoteAddr())) {
            response.sendError(HttpStatus.FORBIDDEN.value(),
                    "Actuator shutdown endpoint is restricted to localhost");
            return;
        }
        filterChain.doFilter(request, response);
    }

    static boolean isLoopbackAddress(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return false;
        }
        String cleaned = remoteAddr.trim();
        if (cleaned.startsWith("[") && cleaned.endsWith("]")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1);
        }
        if ("127.0.0.1".equals(cleaned)
                || "::1".equals(cleaned)
                || "0:0:0:0:0:0:0:1".equals(cleaned)
                || "localhost".equalsIgnoreCase(cleaned)) {
            return true;
        }
        try {
            return InetAddress.getByName(cleaned).isLoopbackAddress();
        } catch (UnknownHostException ex) {
            return false;
        }
    }
}
