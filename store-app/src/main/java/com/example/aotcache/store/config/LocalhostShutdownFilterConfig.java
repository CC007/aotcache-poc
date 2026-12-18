package com.example.aotcache.store.config;

import com.example.aotcache.contract.ApiPaths;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.util.Set;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Restricts {@code /actuator/shutdown} exclusively to loopback requests so standalone local AOT
 * recording and benchmark runs can shut down cleanly without exposing remote shutdown.
 */
@Configuration(proxyBeanMethods = false)
public class LocalhostShutdownFilterConfig {

    private static final Set<String> LOOPBACK_ADDRESSES = Set.of("127.0.0.1", "0:0:0:0:0:0:0:1", "::1");

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> localhostActuatorShutdownFilter() {
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    FilterChain filterChain) throws ServletException, IOException {
                String path = request.getRequestURI();
                if (path != null
                        && (path.equals(ApiPaths.ACTUATOR_SHUTDOWN)
                                || path.endsWith(ApiPaths.ACTUATOR_SHUTDOWN))) {
                    if (!isLoopback(request.getRemoteAddr())) {
                        response.sendError(HttpStatus.FORBIDDEN.value(), "Shutdown endpoint is restricted to localhost");
                        return;
                    }
                }
                filterChain.doFilter(request, response);
            }
        });
        registration.addUrlPatterns(ApiPaths.ACTUATOR_SHUTDOWN);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    static boolean isLoopback(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return false;
        }
        if (LOOPBACK_ADDRESSES.contains(remoteAddr)) {
            return true;
        }
        try {
            return InetAddress.getByName(remoteAddr).isLoopbackAddress();
        } catch (Exception ignored) {
            return false;
        }
    }
}
