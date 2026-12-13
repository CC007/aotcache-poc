package com.example.aotcache.launcher;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;

/**
 * Allocates ephemeral loopback TCP ports for isolated standalone server runs.
 */
public final class PortAllocator {

    private PortAllocator() {
    }

    /**
     * Allocates an available loopback TCP port on {@code 127.0.0.1}.
     */
    public static int allocateAvailablePort() {
        try (ServerSocket socket = new ServerSocket()) {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            int port = socket.getLocalPort();
            if (port <= 0) {
                throw new ProcessLaunchException("Allocated invalid ephemeral port: " + port);
            }
            return port;
        } catch (IOException e) {
            throw new ProcessLaunchException("Failed to allocate an ephemeral loopback port", e);
        }
    }
}
