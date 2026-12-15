package com.example.aotcache.launcher;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Streams stdout and stderr of a spawned JVM process simultaneously into bounded in-memory ring buffers
 * and persistent log files under {@code build/}, preventing OS pipe buffer deadlocks and preserving
 * startup/AOT diagnostic messages even if disk persistence fails.
 */
public final class ProcessOutputCollector implements AutoCloseable {

    public static final int DEFAULT_RING_BUFFER_LINES = 500;

    private final Path stdoutLogFile;
    private final Path stderrLogFile;
    private final RingLineBuffer stdoutBuffer;
    private final RingLineBuffer stderrBuffer;
    private final AtomicReference<IOException> persistenceFailure = new AtomicReference<>();
    private final Thread stdoutReaderThread;
    private final Thread stderrReaderThread;

    public ProcessOutputCollector(Process process, Path logDirectory, String filePrefix) {
        this(process, logDirectory, filePrefix, DEFAULT_RING_BUFFER_LINES);
    }

    public ProcessOutputCollector(
            Process process,
            Path logDirectory,
            String filePrefix,
            int maxRingLines
    ) {
        Objects.requireNonNull(process, "process must not be null");
        Objects.requireNonNull(logDirectory, "logDirectory must not be null");
        Objects.requireNonNull(filePrefix, "filePrefix must not be null");
        if (maxRingLines <= 0) {
            throw new IllegalArgumentException("maxRingLines must be > 0");
        }

        Path normalizedDir = logDirectory.toAbsolutePath().normalize();
        this.stdoutLogFile = normalizedDir.resolve(filePrefix + "-stdout.log");
        this.stderrLogFile = normalizedDir.resolve(filePrefix + "-stderr.log");
        try {
            Files.createDirectories(normalizedDir);
        } catch (IOException e) {
            recordPersistenceFailure(e);
        }

        this.stdoutBuffer = new RingLineBuffer(maxRingLines);
        this.stderrBuffer = new RingLineBuffer(maxRingLines);

        this.stdoutReaderThread = Thread.ofVirtual()
                .name(filePrefix + "-stdout-pump")
                .start(() -> pumpStream(process.getInputStream(), stdoutLogFile, stdoutBuffer));
        this.stderrReaderThread = Thread.ofVirtual()
                .name(filePrefix + "-stderr-pump")
                .start(() -> pumpStream(process.getErrorStream(), stderrLogFile, stderrBuffer));
    }

    public Path stdoutLogFile() {
        return stdoutLogFile;
    }

    public Path stderrLogFile() {
        return stderrLogFile;
    }

    public List<String> recentStdoutLines() {
        return stdoutBuffer.snapshot();
    }

    public List<String> recentStderrLines() {
        return stderrBuffer.snapshot();
    }

    public String stdoutTailText() {
        return String.join(System.lineSeparator(), recentStdoutLines());
    }

    public String stderrTailText() {
        return String.join(System.lineSeparator(), recentStderrLines());
    }

    /**
     * Returns the first disk log-persistence failure encountered while streaming process output, if any.
     * In-memory ring buffers continue draining process stdout/stderr even when log persistence fails.
     */
    public Optional<IOException> persistenceFailure() {
        return Optional.ofNullable(persistenceFailure.get());
    }

    /**
     * Formats a concise diagnostic summary containing log file paths, any log persistence error,
     * and recent stdout/stderr tails.
     */
    public String formatDiagnostics() {
        StringBuilder sb = new StringBuilder(512);
        sb.append("stdoutLog=").append(stdoutLogFile)
                .append(", stderrLog=").append(stderrLogFile);
        IOException logError = persistenceFailure.get();
        if (logError != null) {
            sb.append(", logPersistenceError=")
                    .append(logError.getClass().getSimpleName())
                    .append(": ")
                    .append(logError.getMessage());
        }
        List<String> errLines = recentStderrLines();
        if (!errLines.isEmpty()) {
            sb.append(System.lineSeparator()).append("--- Recent STDERR ---").append(System.lineSeparator());
            sb.append(String.join(System.lineSeparator(), errLines));
        }
        List<String> outLines = recentStdoutLines();
        if (!outLines.isEmpty()) {
            sb.append(System.lineSeparator()).append("--- Recent STDOUT ---").append(System.lineSeparator());
            sb.append(String.join(System.lineSeparator(), outLines));
        }
        return sb.toString();
    }

    /**
     * Waits up to {@code timeout} for stream reader threads to flush after process exit.
     */
    public void awaitDrain(Duration timeout) {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        joinRemaining(stdoutReaderThread, deadlineNanos);
        joinRemaining(stderrReaderThread, deadlineNanos);
    }

    @Override
    public void close() {
        awaitDrain(Duration.ofSeconds(2));
    }

    private static void joinRemaining(Thread thread, long deadlineNanos) {
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0) {
            return;
        }
        try {
            thread.join(Duration.ofNanos(remainingNanos));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void pumpStream(InputStream stream, Path logFile, RingLineBuffer ringBuffer) {
        BufferedWriter writer = openLogWriter(logFile);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                ringBuffer.append(line);
                if (writer != null) {
                    try {
                        writer.write(line);
                        writer.newLine();
                        writer.flush();
                    } catch (IOException writeError) {
                        recordPersistenceFailure(writeError);
                        closeQuietly(writer);
                        writer = null;
                    }
                }
            }
        } catch (IOException ignored) {
            // Process pipe stream closed on process termination
        } finally {
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException closeError) {
                    recordPersistenceFailure(closeError);
                }
            }
        }
    }

    private BufferedWriter openLogWriter(Path logFile) {
        try {
            return Files.newBufferedWriter(
                    logFile,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            );
        } catch (IOException openError) {
            recordPersistenceFailure(openError);
            return null;
        }
    }

    private void recordPersistenceFailure(IOException error) {
        if (!persistenceFailure.compareAndSet(null, error)) {
            IOException first = persistenceFailure.get();
            if (first != null && first != error) {
                first.addSuppressed(error);
            }
        }
    }

    private static void closeQuietly(BufferedWriter writer) {
        try {
            writer.close();
        } catch (IOException ignored) {
        }
    }

    private static final class RingLineBuffer {
        private final int capacity;
        private final Deque<String> lines;

        RingLineBuffer(int capacity) {
            this.capacity = capacity;
            this.lines = new ArrayDeque<>(Math.min(capacity, 128));
        }

        synchronized void append(String line) {
            if (lines.size() >= capacity) {
                lines.removeFirst();
            }
            lines.addLast(line);
        }

        synchronized List<String> snapshot() {
            return new ArrayList<>(lines);
        }
    }
}
