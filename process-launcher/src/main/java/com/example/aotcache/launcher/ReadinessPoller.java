package com.example.aotcache.launcher;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;

/**
 * Low-overhead HTTP/1.1 socket readiness poller that probes {@code http://127.0.0.1:<port><path>}
 * at tight intervals (~1ms) to measure monotonic Time-Until-First-Response (TTFR) with minimal client overhead.
 */
public final class ReadinessPoller {

    private static final String LOOPBACK_HOST = "127.0.0.1";
    private static final int SOCKET_CONNECT_TIMEOUT_MS = 150;
    private static final int SOCKET_READ_TIMEOUT_MS = 1_500;

    private ReadinessPoller() {
    }

    /**
     * Polls {@code http://127.0.0.1:<port><readinessPath>} until the first {@code HTTP 200} response arrives,
     * failing fast if {@code monitoredProcess} (when non-null) terminates prematurely or {@code timeout} expires.
     */
    public static TtfrMeasurement awaitFirstHttp200(
            int port,
            String readinessPath,
            long startNanoTime,
            Duration timeout,
            Duration pollInterval,
            Process monitoredProcess,
            ProcessOutputCollector outputCollector
    ) {
        if (port <= 0 || port > 65535) {
            throw new IllegalArgumentException("port must be between 1 and 65535, got: " + port);
        }
        Objects.requireNonNull(readinessPath, "readinessPath must not be null");
        Objects.requireNonNull(timeout, "timeout must not be null");
        Objects.requireNonNull(pollInterval, "pollInterval must not be null");

        String normalizedPath = readinessPath.startsWith("/") ? readinessPath : "/" + readinessPath;
        byte[] requestBytes = (
                "GET " + normalizedPath + " HTTP/1.1\r\n"
                        + "Host: " + LOOPBACK_HOST + ":" + port + "\r\n"
                        + "Accept: application/json, */*\r\n"
                        + "Connection: close\r\n\r\n"
        ).getBytes(StandardCharsets.US_ASCII);

        InetSocketAddress address = new InetSocketAddress(LOOPBACK_HOST, port);
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        long sleepNanos = Math.max(0L, pollInterval.toNanos());

        int attempts = 0;
        Integer lastStatusCode = null;
        String lastError = null;

        while (true) {
            if (monitoredProcess != null && !monitoredProcess.isAlive()) {
                int exitCode = monitoredProcess.exitValue();
                if (outputCollector != null) {
                    outputCollector.awaitDrain(Duration.ofSeconds(1));
                }
                String diagnostics = outputCollector == null ? "" : System.lineSeparator() + outputCollector.formatDiagnostics();
                throw new ProcessLaunchException(
                        "Standalone JVM process exited prematurely with code " + exitCode
                                + " before HTTP 200 readiness at http://" + LOOPBACK_HOST + ":" + port + normalizedPath
                                + diagnostics
                );
            }

            attempts++;
            try {
                RawHttpResponse response = sendProbe(address, requestBytes);
                lastStatusCode = response.statusCode();
                if (response.statusCode() == 200) {
                    long tFirst = System.nanoTime();
                    long ttfrNanos = Math.max(0L, tFirst - startNanoTime);
                    HealthMetadataResponse metadata = HealthMetadataResponse.fromJsonOrFallback(response.body());
                    return new TtfrMeasurement(
                            startNanoTime,
                            tFirst,
                            ttfrNanos,
                            attempts,
                            response.body(),
                            metadata
                    );
                }
            } catch (IOException e) {
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            }

            if (System.nanoTime() >= deadlineNanos) {
                if (outputCollector != null) {
                    outputCollector.awaitDrain(Duration.ofMillis(250));
                }
                String diagnostics = outputCollector == null ? "" : System.lineSeparator() + outputCollector.formatDiagnostics();
                throw new ProcessLaunchException(
                        "Timed out after " + timeout.toMillis() + " ms (" + attempts + " attempts) waiting for HTTP 200 at http://"
                                + LOOPBACK_HOST + ":" + port + normalizedPath
                                + " (lastStatus=" + lastStatusCode + ", lastError=" + lastError + ")"
                                + diagnostics
                );
            }

            if (sleepNanos > 0L) {
                long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos > 0L) {
                    LockSupport.parkNanos(Math.min(sleepNanos, remainingNanos));
                    if (Thread.currentThread().isInterrupted()) {
                        throw new ProcessLaunchException("Interrupted while polling readiness endpoint");
                    }
                }
            }
        }
    }

    /**
     * Sends a lightweight {@code POST} request (used for {@code POST /actuator/shutdown}) and returns the HTTP status,
     * or {@code -1} if the endpoint is unreachable or disabled.
     */
    static int trySendShutdownPost(int port, String shutdownPath) {
        String normalizedPath = shutdownPath.startsWith("/") ? shutdownPath : "/" + shutdownPath;
        byte[] requestBytes = (
                "POST " + normalizedPath + " HTTP/1.1\r\n"
                        + "Host: " + LOOPBACK_HOST + ":" + port + "\r\n"
                        + "Content-Type: application/json\r\n"
                        + "Content-Length: 0\r\n"
                        + "Connection: close\r\n\r\n"
        ).getBytes(StandardCharsets.US_ASCII);

        InetSocketAddress address = new InetSocketAddress(LOOPBACK_HOST, port);
        try {
            return sendProbe(address, requestBytes).statusCode();
        } catch (IOException ignored) {
            return -1;
        }
    }

    private static RawHttpResponse sendProbe(InetSocketAddress address, byte[] requestBytes) throws IOException {
        try (Socket socket = new Socket()) {
            socket.setTcpNoDelay(true);
            socket.connect(address, SOCKET_CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(SOCKET_READ_TIMEOUT_MS);

            OutputStream out = socket.getOutputStream();
            out.write(requestBytes);
            out.flush();

            InputStream in = new BufferedInputStream(socket.getInputStream(), 4096);
            String statusLine = readAsciiLine(in);
            if (statusLine == null || !statusLine.startsWith("HTTP/")) {
                throw new EOFException("Empty or invalid HTTP status line: " + statusLine);
            }
            int statusCode = parseStatusCode(statusLine);

            int contentLength = -1;
            boolean chunked = false;
            String headerLine;
            while ((headerLine = readAsciiLine(in)) != null && !headerLine.isEmpty()) {
                int colon = headerLine.indexOf(':');
                if (colon > 0) {
                    String name = headerLine.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                    String val = headerLine.substring(colon + 1).trim();
                    if ("content-length".equals(name)) {
                        try {
                            contentLength = Integer.parseInt(val);
                        } catch (NumberFormatException ignored) {
                            contentLength = -1;
                        }
                    } else if ("transfer-encoding".equals(name)
                            && val.toLowerCase(Locale.ROOT).contains("chunked")) {
                        chunked = true;
                    }
                }
            }

            String body;
            if (chunked) {
                body = readChunkedBody(in);
            } else if (contentLength == 0) {
                body = "";
            } else if (contentLength > 0) {
                byte[] buf = in.readNBytes(contentLength);
                body = new String(buf, StandardCharsets.UTF_8);
            } else {
                body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            return new RawHttpResponse(statusCode, body);
        }
    }

    private static int parseStatusCode(String statusLine) throws IOException {
        int firstSpace = statusLine.indexOf(' ');
        if (firstSpace < 0 || firstSpace + 4 > statusLine.length()) {
            throw new IOException("Malformed HTTP status line: " + statusLine);
        }
        try {
            return Integer.parseInt(statusLine.substring(firstSpace + 1, firstSpace + 4));
        } catch (NumberFormatException e) {
            throw new IOException("Malformed HTTP status code in line: " + statusLine, e);
        }
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(128);
        int b;
        boolean readAny = false;
        while ((b = in.read()) != -1) {
            readAny = true;
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                buffer.write(b);
            }
        }
        if (!readAny) {
            return null;
        }
        return buffer.toString(StandardCharsets.US_ASCII);
    }

    private static String readChunkedBody(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(256);
        while (true) {
            String sizeLine = readAsciiLine(in);
            if (sizeLine == null) {
                break;
            }
            int semi = sizeLine.indexOf(';');
            String hex = (semi >= 0 ? sizeLine.substring(0, semi) : sizeLine).trim();
            if (hex.isEmpty()) {
                continue;
            }
            int chunkSize;
            try {
                chunkSize = Integer.parseInt(hex, 16);
            } catch (NumberFormatException e) {
                throw new IOException("Invalid chunk size: " + sizeLine, e);
            }
            if (chunkSize == 0) {
                // Consume trailing CRLF/headers
                readAsciiLine(in);
                break;
            }
            byte[] chunk = in.readNBytes(chunkSize);
            out.write(chunk);
            // Consume CRLF after chunk payload
            readAsciiLine(in);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private record RawHttpResponse(int statusCode, String body) {
    }
}
