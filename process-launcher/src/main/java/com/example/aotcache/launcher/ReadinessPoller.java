package com.example.aotcache.launcher;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * Low-overhead HTTP/1.1 socket readiness poller that probes {@code http://127.0.0.1:<port><path>}
 * at tight intervals (~1ms) to measure monotonic Time-Until-First-Response (TTFR) with minimal client overhead.
 */
public final class ReadinessPoller {

    private static final String LOOPBACK_HOST = "127.0.0.1";
    private static final int SOCKET_CONNECT_TIMEOUT_MS = 150;
    private static final int SOCKET_READ_TIMEOUT_MS = 1_500;
    private static final Duration SHUTDOWN_POST_TIMEOUT = Duration.ofMillis(1_500);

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

            if (System.nanoTime() - deadlineNanos >= 0L) {
                throwTimeout(port, normalizedPath, timeout, attempts, lastStatusCode, lastError, outputCollector);
            }

            attempts++;
            try {
                RawHttpResponse response = sendProbe(address, requestBytes, deadlineNanos);
                lastStatusCode = response.statusCode();
                if (response.statusCode() == 200) {
                    if (response.statusReceivedNanoTime() - deadlineNanos > 0L
                            || System.nanoTime() - deadlineNanos > 0L) {
                        lastError = "SocketTimeoutException: Readiness deadline expired before HTTP 200 response completed";
                    } else {
                        long tFirst = response.statusReceivedNanoTime();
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
                }
            } catch (IOException e) {
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            }

            if (System.nanoTime() - deadlineNanos >= 0L) {
                throwTimeout(port, normalizedPath, timeout, attempts, lastStatusCode, lastError, outputCollector);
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

    private static void throwTimeout(
            int port,
            String normalizedPath,
            Duration timeout,
            int attempts,
            Integer lastStatusCode,
            String lastError,
            ProcessOutputCollector outputCollector
    ) {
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

    /**
     * Sends a lightweight {@code POST} request (used for {@code POST /actuator/shutdown}) and returns the HTTP status,
     * or {@code -1} if the endpoint is unreachable or disabled.
     */
    static int trySendShutdownPost(int port, String shutdownPath) {
        return trySendShutdownPost(port, shutdownPath, SHUTDOWN_POST_TIMEOUT);
    }

    static int trySendShutdownPost(int port, String shutdownPath, Duration timeout) {
        String normalizedPath = shutdownPath.startsWith("/") ? shutdownPath : "/" + shutdownPath;
        byte[] requestBytes = (
                "POST " + normalizedPath + " HTTP/1.1\r\n"
                        + "Host: " + LOOPBACK_HOST + ":" + port + "\r\n"
                        + "Content-Type: application/json\r\n"
                        + "Content-Length: 0\r\n"
                        + "Connection: close\r\n\r\n"
        ).getBytes(StandardCharsets.US_ASCII);

        InetSocketAddress address = new InetSocketAddress(LOOPBACK_HOST, port);
        long deadlineNanos = System.nanoTime() + Math.max(1L, timeout.toNanos());
        try {
            return sendProbe(address, requestBytes, deadlineNanos).statusCode();
        } catch (IOException ignored) {
            return -1;
        }
    }

    private static RawHttpResponse sendProbe(
            InetSocketAddress address,
            byte[] requestBytes,
            long deadlineNanos
    ) throws IOException {
        try (Socket socket = new Socket()) {
            socket.setTcpNoDelay(true);
            int connectTimeoutMs = remainingTimeoutMillis(deadlineNanos, SOCKET_CONNECT_TIMEOUT_MS);
            socket.connect(address, connectTimeoutMs);

            updateSoTimeout(socket, deadlineNanos);
            OutputStream out = socket.getOutputStream();
            out.write(requestBytes);
            out.flush();

            InputStream in = new BufferedInputStream(socket.getInputStream(), 4096);
            String statusLine = readAsciiLine(socket, in, deadlineNanos);
            if (statusLine == null || !statusLine.startsWith("HTTP/")) {
                throw new EOFException("Empty or invalid HTTP status line: " + statusLine);
            }
            int statusCode = parseStatusCode(statusLine);
            long statusReceivedNanoTime = System.nanoTime();
            ensureBeforeDeadline(deadlineNanos);

            int contentLength = -1;
            boolean chunked = false;
            String headerLine;
            while ((headerLine = readAsciiLine(socket, in, deadlineNanos)) != null && !headerLine.isEmpty()) {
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
                body = readChunkedBody(socket, in, deadlineNanos);
            } else if (contentLength == 0) {
                body = "";
            } else if (contentLength > 0) {
                byte[] buf = readExactBytes(socket, in, contentLength, deadlineNanos);
                body = new String(buf, StandardCharsets.UTF_8);
            } else {
                body = new String(readToEof(socket, in, deadlineNanos), StandardCharsets.UTF_8);
            }
            ensureBeforeDeadline(deadlineNanos);
            return new RawHttpResponse(statusCode, statusReceivedNanoTime, body);
        }
    }

    private static void ensureBeforeDeadline(long deadlineNanos) throws SocketTimeoutException {
        if (System.nanoTime() - deadlineNanos >= 0L) {
            throw new SocketTimeoutException("Readiness deadline expired");
        }
    }

    private static int remainingTimeoutMillis(long deadlineNanos, int maxMillis) throws SocketTimeoutException {
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0L) {
            throw new SocketTimeoutException("Readiness deadline expired");
        }
        long ceilMillis = (remainingNanos + 999_999L) / 1_000_000L;
        long clamped = Math.min(maxMillis, Math.max(1L, ceilMillis));
        return (int) Math.min(Integer.MAX_VALUE, clamped);
    }

    private static void updateSoTimeout(Socket socket, long deadlineNanos) throws IOException {
        socket.setSoTimeout(remainingTimeoutMillis(deadlineNanos, SOCKET_READ_TIMEOUT_MS));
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

    private static String readAsciiLine(Socket socket, InputStream in, long deadlineNanos) throws IOException {
        updateSoTimeout(socket, deadlineNanos);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(128);
        int b;
        boolean readAny = false;
        while (true) {
            if (in.available() == 0) {
                updateSoTimeout(socket, deadlineNanos);
            } else {
                ensureBeforeDeadline(deadlineNanos);
            }
            b = in.read();
            if (b == -1) {
                break;
            }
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

    private static byte[] readExactBytes(
            Socket socket,
            InputStream in,
            int length,
            long deadlineNanos
    ) throws IOException {
        byte[] result = new byte[length];
        int offset = 0;
        while (offset < length) {
            updateSoTimeout(socket, deadlineNanos);
            int read = in.read(result, offset, length - offset);
            if (read == -1) {
                throw new EOFException("Unexpected EOF after " + offset + " of " + length + " bytes");
            }
            offset += read;
        }
        ensureBeforeDeadline(deadlineNanos);
        return result;
    }

    private static byte[] readToEof(Socket socket, InputStream in, long deadlineNanos) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(256);
        byte[] chunk = new byte[1024];
        while (true) {
            updateSoTimeout(socket, deadlineNanos);
            int read = in.read(chunk);
            if (read == -1) {
                break;
            }
            out.write(chunk, 0, read);
        }
        ensureBeforeDeadline(deadlineNanos);
        return out.toByteArray();
    }

    private static String readChunkedBody(Socket socket, InputStream in, long deadlineNanos) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(256);
        while (true) {
            String sizeLine = readAsciiLine(socket, in, deadlineNanos);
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
            if (chunkSize < 0) {
                throw new IOException("Negative chunk size: " + sizeLine);
            }
            if (chunkSize == 0) {
                // Consume trailing headers until empty CRLF line or EOF
                String trailer;
                while ((trailer = readAsciiLine(socket, in, deadlineNanos)) != null && !trailer.isEmpty()) {
                    // discard trailer header
                }
                break;
            }
            byte[] chunk = readExactBytes(socket, in, chunkSize, deadlineNanos);
            out.write(chunk);
            // Consume CRLF after chunk payload
            readAsciiLine(socket, in, deadlineNanos);
        }
        ensureBeforeDeadline(deadlineNanos);
        return out.toString(StandardCharsets.UTF_8);
    }

    private record RawHttpResponse(int statusCode, long statusReceivedNanoTime, String body) {
    }
}
