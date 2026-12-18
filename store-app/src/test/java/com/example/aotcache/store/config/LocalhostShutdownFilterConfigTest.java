package com.example.aotcache.store.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

class LocalhostShutdownFilterConfigTest {

    private final LocalhostShutdownFilterConfig config = new LocalhostShutdownFilterConfig();

    @Test
    void allowsLoopbackRequestsAndRejectsNonLocalhostShutdownRequests() throws Exception {
        FilterRegistrationBean<OncePerRequestFilter> registration = config.localhostActuatorShutdownFilter();
        OncePerRequestFilter filter = registration.getFilter();

        MockHttpServletRequest ipv4Local = new MockHttpServletRequest("POST", "/actuator/shutdown");
        ipv4Local.setRemoteAddr("127.0.0.1");
        MockHttpServletResponse ipv4Response = new MockHttpServletResponse();
        FilterChain ipv4Chain = new MockFilterChain();
        filter.doFilter(ipv4Local, ipv4Response, ipv4Chain);
        assertThat(ipv4Response.getStatus()).isEqualTo(HttpStatus.OK.value());

        MockHttpServletRequest ipv6Local = new MockHttpServletRequest("POST", "/actuator/shutdown");
        ipv6Local.setRemoteAddr("::1");
        MockHttpServletResponse ipv6Response = new MockHttpServletResponse();
        filter.doFilter(ipv6Local, ipv6Response, new MockFilterChain());
        assertThat(ipv6Response.getStatus()).isEqualTo(HttpStatus.OK.value());

        MockHttpServletRequest remoteAttempt = new MockHttpServletRequest("POST", "/actuator/shutdown");
        remoteAttempt.setRemoteAddr("198.51.100.42");
        MockHttpServletResponse remoteResponse = new MockHttpServletResponse();
        filter.doFilter(remoteAttempt, remoteResponse, new MockFilterChain());
        assertThat(remoteResponse.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    void isLoopbackRecognizesIpv4AndIpv6LoopbackAndRejectsRemoteOrBlank() {
        assertThat(LocalhostShutdownFilterConfig.isLoopback("127.0.0.1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("::1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("0:0:0:0:0:0:0:1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("203.0.113.42")).isFalse();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("")).isFalse();
        assertThat(LocalhostShutdownFilterConfig.isLoopback(null)).isFalse();
    }
}
