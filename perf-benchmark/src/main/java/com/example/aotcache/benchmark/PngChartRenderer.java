package com.example.aotcache.benchmark;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;

/** Renders startup and per-request latency measurements, expressed in milliseconds. */
public enum PngChartRenderer {
    ; // no instance

    private static final int WIDTH = 1200;
    private static final int HEIGHT = 760;
    private static final int LEFT = 110;
    private static final int RIGHT = 1140;
    private static final int PLOT_TOP = 150;
    private static final int PLOT_BOTTOM = 455;
    private static final Color BASELINE = new Color(34, 101, 174);
    private static final Color CACHED = new Color(218, 91, 39);
    private static final Color INK = new Color(35, 40, 48);
    private static final Color GRID = new Color(220, 225, 230);

    /** One benchmark mode, with TTFR and request latency in milliseconds. */
    public record Trial(Mode mode, double startupMillis, List<Double> latencyMillis) {
        public Trial {
            if (mode == null || latencyMillis == null) {
                throw new IllegalArgumentException("mode and latency series are required");
            }
            validateMillis(startupMillis);
            latencyMillis = List.copyOf(latencyMillis);
            latencyMillis.forEach(PngChartRenderer::validateMillis);
        }
    }

    public enum Mode {
        BASELINE("Baseline", PngChartRenderer.BASELINE),
        CACHED("Cached", PngChartRenderer.CACHED);

        private final String label;
        private final Color color;

        Mode(String label, Color color) {
            this.label = label;
            this.color = color;
        }
    }

    /** Writes a PNG to the given path. Each mode can occur at most once. */
    public static void render(Path output, List<Trial> trials) throws IOException {
        var data = List.copyOf(trials);
        if (data.stream().map(Trial::mode).distinct().count() != data.size()) {
            throw new IllegalArgumentException("each benchmark mode can occur only once");
        }
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            draw(graphics, data);
        } finally {
            graphics.dispose();
        }
        if (!ImageIO.write(image, "png", output.toFile())) {
            throw new IOException("No PNG writer available");
        }
    }

    private static void validateMillis(double value) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException("measurements must be finite and nonnegative");
        }
    }

    private static void draw(Graphics2D graphics, List<Trial> trials) {
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, WIDTH, HEIGHT);
        graphics.setColor(INK);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
        graphics.drawString("Benchmark latency and startup", LEFT, 42);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        graphics.drawString("Request latency (ms)", LEFT, 108);
        var legendX = LEFT;
        for (var trial : trials) {
            graphics.setColor(trial.mode().color);
            graphics.fillRect(legendX, 62, 18, 12);
            graphics.setColor(INK);
            graphics.drawString(trial.mode().label, legendX + 25, 73);
            legendX += 155;
        }
        drawLatency(graphics, trials);
        drawStartup(graphics, trials);
    }

    private static void drawLatency(Graphics2D graphics, List<Trial> trials) {
        var max = trials.stream().flatMap(trial -> trial.latencyMillis().stream())
                .mapToDouble(Double::doubleValue).max().orElse(0);
        var scale = max > 0 ? max : 1;
        var maxPoints = trials.stream().mapToInt(trial -> trial.latencyMillis().size()).max().orElse(0);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        for (var tick = 0; tick <= 4; tick++) {
            var y = PLOT_BOTTOM - (PLOT_BOTTOM - PLOT_TOP) * tick / 4;
            graphics.setColor(GRID);
            graphics.drawLine(LEFT, y, RIGHT, y);
            graphics.setColor(INK);
            graphics.drawString(format(scale * (tick / 4.0)), 15, y + 5);
        }
        graphics.drawLine(LEFT, PLOT_TOP, LEFT, PLOT_BOTTOM);
        graphics.drawLine(LEFT, PLOT_BOTTOM, RIGHT, PLOT_BOTTOM);
        graphics.drawString("Request number", (LEFT + RIGHT) / 2 - 50, PLOT_BOTTOM + 48);
        if (maxPoints > 0) {
            graphics.drawString("1", LEFT - 4, PLOT_BOTTOM + 22);
            if (maxPoints > 1) {
                var label = Integer.toString(maxPoints);
                graphics.drawString(label, RIGHT - graphics.getFontMetrics().stringWidth(label), PLOT_BOTTOM + 22);
            }
        }
        graphics.setStroke(new BasicStroke(2.5f));
        for (var trial : trials) {
            graphics.setColor(trial.mode().color);
            var values = trial.latencyMillis();
            var previousX = LEFT;
            var previousY = PLOT_BOTTOM;
            for (var i = 0; i < values.size(); i++) {
                var x = maxPoints <= 1 ? LEFT : LEFT + (int) ((long) (RIGHT - LEFT) * i / (maxPoints - 1));
                var y = PLOT_BOTTOM - (int) Math.round((values.get(i) / scale) * (PLOT_BOTTOM - PLOT_TOP));
                if (i > 0) {
                    graphics.drawLine(previousX, previousY, x, y);
                }
                if (values.size() == 1) {
                    graphics.fillOval(x - 4, y - 4, 9, 9);
                }
                previousX = x;
                previousY = y;
            }
        }
    }

    private static void drawStartup(Graphics2D graphics, List<Trial> trials) {
        graphics.setColor(INK);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 16));
        graphics.drawString("Time to first response (ms)", LEFT, 555);
        var max = trials.stream().mapToDouble(Trial::startupMillis).max().orElse(0);
        var scale = max > 0 ? max : 1;
        var y = 580;
        for (var trial : trials) {
            graphics.setColor(INK);
            graphics.drawString(trial.mode().label, LEFT, y + 16);
            graphics.setColor(trial.mode().color);
            var barWidth = (int) Math.round(trial.startupMillis() / scale * 650);
            graphics.fillRect(LEFT + 110, y, barWidth, 22);
            graphics.setColor(INK);
            graphics.drawString(format(trial.startupMillis()) + " ms", LEFT + 120 + barWidth, y + 17);
            y += 42;
        }
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
