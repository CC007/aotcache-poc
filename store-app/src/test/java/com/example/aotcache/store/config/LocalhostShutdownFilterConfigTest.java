package com.example.aotcache.store.config;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LocalhostShutdownFilterConfigTest {

    private final LocalhostShutdownFilterConfig config = new LocalhostShutdownFilterConfig();

    @Test
    void allowsIpv4AndIpv6LoopbackRequestsToActuatorShutdown() throws Exception {
        var filter = requireNonNull(config.localhostActuatorShutdownFilter().getFilter());

        var ipv4Local = new MockHttpServletRequest("POST", "/actuator/shutdown");
        ipv4Local.setRemoteAddr("127.0.0.1");
        var ipv4Response = new MockHttpServletResponse();
        filter.doFilter(ipv4Local, ipv4Response, new MockFilterChain());
        assertThat(ipv4Response.getStatus()).isEqualTo(HttpStatus.OK.value());

        var ipv6Local = new MockHttpServletRequest("POST", "/actuator/shutdown");
        ipv6Local.setRemoteAddr("::1");
        var ipv6Response = new MockHttpServletResponse();
        filter.doFilter(ipv6Local, ipv6Response, new MockFilterChain());
        assertThat(ipv6Response.getStatus()).isEqualTo(HttpStatus.OK.value());
    }

    @Test
    void rejectsNonLocalhostRequestsToActuatorShutdownWithForbidden() throws Exception {
        var filter = requireNonNull(config.localhostActuatorShutdownFilter().getFilter());

        var remoteAttempt = new MockHttpServletRequest("POST", "/actuator/shutdown");
        remoteAttempt.setRemoteAddr("198.51.100.42");
        var remoteResponse = new MockHttpServletResponse();
        filter.doFilter(remoteAttempt, remoteResponse, new MockFilterChain());

        assertThat(remoteResponse.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    void isLoopbackRecognizesLoopbackAddressesAndRejectsRemoteOrBlank() {
        assertThat(LocalhostShutdownFilterConfig.isLoopback("127.0.0.1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("::1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("0:0:0:0:0:0:0:1")).isTrue();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("203.0.113.42")).isFalse();
        assertThat(LocalhostShutdownFilterConfig.isLoopback("")).isFalse();
        assertThat(LocalhostShutdownFilterConfig.isLoopback(null)).isFalse();
    }
}
