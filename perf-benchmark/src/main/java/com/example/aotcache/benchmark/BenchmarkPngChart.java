package com.example.aotcache.benchmark;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;

import static java.util.Objects.requireNonNull;

/** Headless chart of completed startups and individual post-startup requests. */
public enum BenchmarkPngChart {
    ; // no instance

    public static final int WIDTH = 1200;
    public static final int HEIGHT = 760;
    public static final String FILENAME = "latency-graph.png";
    static final Color BASELINE = new Color(28, 93, 164);
    static final Color CACHE = new Color(194, 91, 24);
    private static final Color TEXT = new Color(35, 40, 48);
    private static final Color GRID = new Color(220, 224, 230);
    private static final int LEFT = 110;
    private static final int RIGHT = 1140;
    private static final int START_TOP = 150;
    private static final int START_BOTTOM = 315;
    private static final int REQUEST_TOP = 435;
    private static final int REQUEST_BOTTOM = 650;

    /** Writes a PNG independently of any HTML report. Parent directories are created as needed. */
    public static void write(BenchmarkSuiteResult suite, Path file) throws IOException {
        requireNonNull(suite, "suite");
        requireNonNull(file, "file");
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            draw(g, suite);
        } finally {
            g.dispose();
        }
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        if (!ImageIO.write(image, "png", file.toFile())) {
            throw new IOException("No PNG writer available");
        }
    }

    private static void draw(Graphics2D g, BenchmarkSuiteResult suite) {
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.setColor(TEXT);
        g.drawString("Cold-start and request latency", LEFT, 38);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        g.drawString("Each dot is a measurement; startup points are completed runs only.", LEFT, 63);
        marker(g, BASELINE, 120, 87, true);
        g.setColor(TEXT);
        g.drawString("Baseline (cache disabled)", 133, 92);
        marker(g, CACHE, 350, 87, true);
        g.setColor(TEXT);
        g.drawString("Cached (cache enabled)", 363, 92);
        marker(g, TEXT, 570, 87, false);
        g.setColor(TEXT);
        g.drawString("Failed / mismatched request", 584, 92);

        var maxTtfr = suite.runs().stream().mapToLong(BenchmarkRunResult::ttfrNanos).max().orElse(0L);
        var maxRequest = suite.runs().stream().flatMap(run -> run.samples().stream())
                .mapToLong(RequestSample::latencyNanos).max().orElse(0L);
        var maxSequence = suite.runs().stream().flatMap(run -> run.samples().stream())
                .mapToInt(RequestSample::sequenceIndex).max().orElse(0);
        title(g, "Startup: time to first successful response (ms)", START_TOP - 18);
        axes(g, START_TOP, START_BOTTOM, maxTtfr);
        title(g, "Post-startup: individual request latency (ms)", REQUEST_TOP - 18);
        axes(g, REQUEST_TOP, REQUEST_BOTTOM, maxRequest);
        g.drawString("Completed run index (1-based)", LEFT, START_BOTTOM + 40);
        g.drawString("Request sequence index (0-based)", LEFT, REQUEST_BOTTOM + 40);

        if (suite.runs().isEmpty()) {
            g.drawString("No completed runs", LEFT + 20, START_TOP + 30);
        }
        var hasRequests = false;
        for (var i = 0; i < suite.runs().size(); i++) {
            var run = suite.runs().get(i);
            var color = run.aotCacheEnabled() ? CACHE : BASELINE;
            var x = xPosition(i, Math.max(1, suite.runs().size() - 1));
            marker(g, color, x, yPosition(run.ttfrNanos(), maxTtfr, START_TOP, START_BOTTOM), true);
            g.setColor(TEXT);
            g.drawString(Integer.toString(i + 1), x - 4, START_BOTTOM + 18);
            for (var sample : run.samples()) {
                hasRequests = true;
                var success = sample.httpStatus() == sample.expectedHttpStatus()
                        && sample.observedBranch() == sample.expectedBranch();
                marker(g, color, xPosition(sample.sequenceIndex(), Math.max(1, maxSequence)),
                        yPosition(sample.latencyNanos(), maxRequest, REQUEST_TOP, REQUEST_BOTTOM), success);
            }
        }
        if (!hasRequests) {
            g.setColor(TEXT);
            g.drawString("No request measurements", LEFT + 20, REQUEST_TOP + 30);
        }
        g.setColor(TEXT);
        g.drawString("0", LEFT - 4, REQUEST_BOTTOM + 18);
        if (maxSequence > 0) {
            g.drawString(Integer.toString(maxSequence), RIGHT - 10, REQUEST_BOTTOM + 18);
        }
    }

    private static void title(Graphics2D g, String title, int y) {
        g.setColor(TEXT);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 16));
        g.drawString(title, LEFT, y);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
    }

    private static void axes(Graphics2D g, int top, int bottom, long maximumNanos) {
        for (var i = 0; i <= 4; i++) {
            var y = bottom - (bottom - top) * i / 4;
            g.setColor(GRID);
            g.drawLine(LEFT, y, RIGHT, y);
            g.setColor(TEXT);
            var label = String.format(Locale.ROOT, "%.2f", maximumNanos / 1_000_000.0 * i / 4);
            g.drawString(label, LEFT - 12 - g.getFontMetrics().stringWidth(label), y + 5);
        }
        g.drawLine(LEFT, top, LEFT, bottom);
        g.drawLine(LEFT, bottom, RIGHT, bottom);
    }

    private static int xPosition(int index, int maximum) {
        return LEFT + (int) Math.round((RIGHT - LEFT) * (index / (double) maximum));
    }

    private static int yPosition(long value, long maximum, int top, int bottom) {
        return maximum == 0 ? bottom : bottom - (int) Math.round((bottom - top) * (value / (double) maximum));
    }

    private static void marker(Graphics2D g, Color color, int x, int y, boolean success) {
        g.setColor(color);
        if (success) {
            g.fillOval(x - 5, y - 5, 11, 11);
        } else {
            g.setStroke(new BasicStroke(2));
            g.drawLine(x - 5, y - 5, x + 5, y + 5);
            g.drawLine(x - 5, y + 5, x + 5, y - 5);
            g.setStroke(new BasicStroke(1));
        }
    }
}
