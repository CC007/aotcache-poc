package com.example.aotcache.store.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import static com.example.aotcache.contract.ApiPaths.ACTUATOR_SHUTDOWN;

/**
 * Restricts {@code /actuator/shutdown} exclusively to loopback requests so standalone local AOT
 * recording and benchmark runs can shut down cleanly without exposing remote shutdown.
 */
@Configuration(proxyBeanMethods = false)
public class LocalhostShutdownFilterConfig {

    private static final Set<String> LOOPBACK_ADDRESSES = Set.of("127.0.0.1", "0:0:0:0:0:0:0:1", "::1");

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> localhostActuatorShutdownFilter() {
        var registration = new FilterRegistrationBean<OncePerRequestFilter>();
        registration.setFilter(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    FilterChain filterChain) throws ServletException, IOException {
                var path = request.getRequestURI();
                if (path != null
                        && (path.equals(ACTUATOR_SHUTDOWN)
                                || path.endsWith(ACTUATOR_SHUTDOWN))) {
                    if (!isLoopback(request.getRemoteAddr())) {
                        response.sendError(HttpStatus.FORBIDDEN.value(), "Shutdown endpoint is restricted to localhost");
                        return;
                    }
                }
                filterChain.doFilter(request, response);
            }
        });
        registration.addUrlPatterns(ACTUATOR_SHUTDOWN);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    static boolean isLoopback(@Nullable String remoteAddr) {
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
