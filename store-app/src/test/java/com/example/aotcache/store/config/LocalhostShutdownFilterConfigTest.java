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
    void allowsLoopbackRequestsAndRejectsNonLocalhostShutdownRequests() throws Exception {
        var registration = config.localhostActuatorShutdownFilter();
        var filter = requireNonNull(registration.getFilter());

        var ipv4Local = new MockHttpServletRequest("POST", "/actuator/shutdown");
        ipv4Local.setRemoteAddr("127.0.0.1");
        var ipv4Response = new MockHttpServletResponse();
        var ipv4Chain = new MockFilterChain();
        filter.doFilter(ipv4Local, ipv4Response, ipv4Chain);
        assertThat(ipv4Response.getStatus()).isEqualTo(HttpStatus.OK.value());

        var ipv6Local = new MockHttpServletRequest("POST", "/actuator/shutdown");
        ipv6Local.setRemoteAddr("::1");
        var ipv6Response = new MockHttpServletResponse();
        filter.doFilter(ipv6Local, ipv6Response, new MockFilterChain());
        assertThat(ipv6Response.getStatus()).isEqualTo(HttpStatus.OK.value());

        var remoteAttempt = new MockHttpServletRequest("POST", "/actuator/shutdown");
        remoteAttempt.setRemoteAddr("198.51.100.42");
        var remoteResponse = new MockHttpServletResponse();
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
