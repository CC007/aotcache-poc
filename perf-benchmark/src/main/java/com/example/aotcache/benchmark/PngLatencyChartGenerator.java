package com.example.aotcache.benchmark;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Headless Java2D PNG chart renderer ({@code latency-graph.png}) supporting both single-run
 * ({@code true} or {@code false}) and side-by-side {@code compare} overlay modes.
 *
 * <p>Uses {@link BufferedImage} + {@link Graphics2D} with anti-aliased rendering, titled axes,
 * gridlines, cold-start TTFR callout inset bar, raw &amp; smoothed post-startup latency curves,
 * legend, and percentile annotations.
 */
public final class PngLatencyChartGenerator {

    public static final String CHART_FILENAME = "latency-graph.png";
    public static final int DEFAULT_WIDTH = 1360;
    public static final int DEFAULT_HEIGHT = 820;

    private static final Color BG_CANVAS = new Color(248, 250, 252);
    private static final Color BG_PANEL = Color.WHITE;
    private static final Color BORDER_SUBTLE = new Color(226, 232, 240);
    private static final Color GRID_LINE = new Color(226, 232, 240);
    private static final Color AXIS_LINE = new Color(100, 116, 139);
    private static final Color TEXT_PRIMARY = new Color(15, 23, 42);
    private static final Color TEXT_SECONDARY = new Color(71, 85, 105);

    private static final Color OFF_RAW = new Color(234, 88, 12, 95);
    private static final Color OFF_TREND = new Color(180, 62, 10);
    private static final Color OFF_BAR = new Color(234, 88, 12);

    private static final Color ON_RAW = new Color(2, 132, 199, 95);
    private static final Color ON_TREND = new Color(3, 105, 161);
    private static final Color ON_BAR = new Color(2, 132, 199);

    private static final Color BADGE_GREEN_BG = new Color(220, 252, 231);
    private static final Color BADGE_GREEN_TEXT = new Color(21, 128, 61);

    private final int width;
    private final int height;

    public PngLatencyChartGenerator() {
        this(DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public PngLatencyChartGenerator(int width, int height) {
        if (width < 480 || height < 360) {
            throw new IllegalArgumentException("Chart dimensions must be >= 480x360, got " + width + "x" + height);
        }
        this.width = width;
        this.height = height;
    }

    public Path generate(BenchmarkSuiteResult suiteResult, Path outputDir) {
        Objects.requireNonNull(suiteResult, "suiteResult must not be null");
        Objects.requireNonNull(outputDir, "outputDir must not be null");

        System.setProperty("java.awt.headless", "true");
        BufferedImage image = renderImage(suiteResult);
        try {
            Files.createDirectories(outputDir);
            Path pngPath = outputDir.resolve(CHART_FILENAME).toAbsolutePath().normalize();
            boolean written = ImageIO.write(image, "png", pngPath.toFile());
            if (!written) {
                throw new IllegalStateException("No PNG ImageWriter available to write " + pngPath);
            }
            return pngPath;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write PNG latency chart to " + outputDir, e);
        }
    }

    public BufferedImage renderImage(BenchmarkSuiteResult suite) {
        Objects.requireNonNull(suite, "suite must not be null");
        System.setProperty("java.awt.headless", "true");

        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            // Outer background
            g.setColor(BG_CANVAS);
            g.fillRect(0, 0, width, height);

            Font titleFont = new Font(Font.SANS_SERIF, Font.BOLD, 22);
            Font subtitleFont = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
            Font sectionFont = new Font(Font.SANS_SERIF, Font.BOLD, 15);
            Font labelFont = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
            Font boldLabelFont = new Font(Font.SANS_SERIF, Font.BOLD, 12);
            Font axisTitleFont = new Font(Font.SANS_SERIF, Font.BOLD, 13);

            // Header Banner
            drawHeader(g, suite, titleFont, subtitleFont);

            // Top Inset Card: Cold-Start TTFR Bar Chart & Percentile Callout
            int marginX = 28;
            int ttfrCardY = 82;
            int ttfrCardH = suite.runs().size() > 1 ? 156 : 122;
            int cardW = width - marginX * 2;
            drawTtfrCalloutCard(g, suite, marginX, ttfrCardY, cardW, ttfrCardH, sectionFont, boldLabelFont, labelFont);

            // Main Plot Card: Post-Startup Request Latency Curve
            int plotCardY = ttfrCardY + ttfrCardH + 18;
            int plotCardH = height - plotCardY - 24;
            drawLatencyCurveCard(g, suite, marginX, plotCardY, cardW, plotCardH,
                    sectionFont, axisTitleFont, boldLabelFont, labelFont);
        } finally {
            g.dispose();
        }
        return img;
    }

    private void drawHeader(Graphics2D g, BenchmarkSuiteResult suite, Font titleFont, Font subtitleFont) {
        g.setColor(new Color(15, 23, 42));
        g.fillRoundRect(28, 16, width - 56, 54, 14, 14);

        g.setColor(Color.WHITE);
        g.setFont(titleFont);
        String modeLabel = suite.isComparison()
                ? "AOTCache OFF vs ON Comparison"
                : suite.runs().getFirst().runLabel();
        g.drawString("Project Leyden AOTCache Benchmark — " + modeLabel, 46, 42);

        g.setColor(new Color(203, 213, 225));
        g.setFont(subtitleFont);
        String meta = String.format(
                Locale.ROOT,
                "DB Engine: %s  |  Requests/Run: %d  |  Seed: %d  |  JVM: %s",
                suite.dbEngine().propertyValue().toUpperCase(Locale.ROOT),
                suite.requestCount(),
                suite.seed(),
                suite.benchmarkJvmVersion()
        );
        g.drawString(meta, 46, 61);
    }

    private void drawTtfrCalloutCard(
            Graphics2D g,
            BenchmarkSuiteResult suite,
            int cardX,
            int cardY,
            int cardW,
            int cardH,
            Font sectionFont,
            Font boldLabelFont,
            Font labelFont
    ) {
        drawCardBackground(g, cardX, cardY, cardW, cardH);

        g.setColor(TEXT_PRIMARY);
        g.setFont(sectionFont);
        g.drawString("Cold-Start Time-Until-First-Response (TTFR) & Percentile Summary", cardX + 20, cardY + 26);

        if (suite.isComparison()) {
            ComparisonSummary cmp = suite.comparison();
            String pillText = String.format(
                    Locale.ROOT,
                    "TTFR Speedup: %.2fx (%+.1f%% / %+.1f ms)",
                    cmp.ttfrSpeedupFactor(),
                    -cmp.ttfrReductionPercent(),
                    -cmp.ttfrDeltaMillis()
            );
            g.setFont(boldLabelFont);
            FontMetrics fm = g.getFontMetrics();
            int pillW = fm.stringWidth(pillText) + 22;
            int pillX = cardX + cardW - pillW - 20;
            g.setColor(BADGE_GREEN_BG);
            g.fillRoundRect(pillX, cardY + 10, pillW, 24, 12, 12);
            g.setColor(BADGE_GREEN_TEXT);
            g.drawString(pillText, pillX + 11, cardY + 26);
        }

        List<SingleRunResult> runs = suite.runs();
        double maxTtfr = runs.stream().mapToDouble(SingleRunResult::ttfrMillis).max().orElse(1.0);
        if (maxTtfr <= 0.0) {
            maxTtfr = 1.0;
        }

        int barStartX = cardX + 175;
        int maxBarW = Math.max(220, cardW - 640);
        int statsX = barStartX + maxBarW + 100;

        for (int i = 0; i < runs.size(); i++) {
            SingleRunResult run = runs.get(i);
            int rowY = cardY + 46 + i * 48;
            Color barColor = run.aotCacheEnabled() ? ON_BAR : OFF_BAR;

            g.setColor(TEXT_PRIMARY);
            g.setFont(boldLabelFont);
            g.drawString(run.runLabel(), cardX + 20, rowY + 18);

            // Track background
            g.setColor(new Color(241, 245, 249));
            g.fillRoundRect(barStartX, rowY + 2, maxBarW, 24, 8, 8);

            // Filled TTFR bar
            int barW = Math.max(8, (int) Math.round((run.ttfrMillis() / maxTtfr) * maxBarW));
            g.setColor(barColor);
            g.fillRoundRect(barStartX, rowY + 2, barW, 24, 8, 8);

            g.setColor(TEXT_PRIMARY);
            g.setFont(boldLabelFont);
            g.drawString(String.format(Locale.ROOT, "%.2f ms", run.ttfrMillis()),
                    barStartX + barW + 10, rowY + 18);

            // Right-hand percentile callout summary
            LatencyStats st = run.stats();
            String summary = String.format(
                    Locale.ROOT,
                    "p50: %.2f ms  |  p90: %.2f ms  |  p95: %.2f ms  |  p99: %.2f ms  |  %.0f req/s",
                    st.p50Millis(),
                    st.p90Millis(),
                    st.p95Millis(),
                    st.p99Millis(),
                    st.throughputRequestsPerSec()
            );
            g.setColor(TEXT_SECONDARY);
            g.setFont(labelFont);
            g.drawString(summary, statsX, rowY + 18);
        }
    }

    private void drawLatencyCurveCard(
            Graphics2D g,
            BenchmarkSuiteResult suite,
            int cardX,
            int cardY,
            int cardW,
            int cardH,
            Font sectionFont,
            Font axisTitleFont,
            Font boldLabelFont,
            Font labelFont
    ) {
        drawCardBackground(g, cardX, cardY, cardW, cardH);

        g.setColor(TEXT_PRIMARY);
        g.setFont(sectionFont);
        g.drawString("Post-Startup HTTP Request Latency Across Calls 1.." + suite.requestCount(),
                cardX + 20, cardY + 28);

        // Legend on top-right of plot card
        drawLegend(g, suite, cardX + cardW - 560, cardY + 12, boldLabelFont);

        int plotLeft = cardX + 82;
        int plotRight = cardX + cardW - 36;
        int plotTop = cardY + 52;
        int plotBottom = cardY + cardH - 54;
        int plotW = Math.max(100, plotRight - plotLeft);
        int plotH = Math.max(100, plotBottom - plotTop);

        int maxN = suite.runs().stream()
                .mapToInt(r -> r.samples().size())
                .max()
                .orElse(1);
        maxN = Math.max(1, maxN);

        double rawMaxY = suite.runs().stream()
                .flatMap(r -> r.samples().stream())
                .mapToDouble(RequestSample::latencyMillis)
                .max()
                .orElse(10.0);
        double maxY = HtmlSvgReportGenerator.niceAxisUpper(Math.max(1.0, rawMaxY * 1.08));

        // Gridlines & Y-axis ticks
        int yTicks = 6;
        Stroke thinGrid = new BasicStroke(1.0f);
        g.setStroke(thinGrid);
        g.setFont(labelFont);
        FontMetrics fm = g.getFontMetrics();

        for (int t = 0; t <= yTicks; t++) {
            double frac = (double) t / yTicks;
            double val = maxY * (1.0 - frac);
            int y = plotTop + (int) Math.round(frac * plotH);

            g.setColor(GRID_LINE);
            g.drawLine(plotLeft, y, plotRight, y);

            String tickText = String.format(Locale.ROOT, "%.2f", val);
            g.setColor(TEXT_SECONDARY);
            g.drawString(tickText, plotLeft - fm.stringWidth(tickText) - 10, y + 4);
        }

        // Vertical X-axis gridlines & ticks
        int xTicks = Math.min(maxN, 8);
        for (int t = 0; t <= xTicks; t++) {
            int seq = maxN == 1 ? 1 : (int) Math.round(1 + ((double) t / xTicks) * (maxN - 1));
            int x = (int) Math.round(mapX(seq, maxN, plotLeft, plotW));

            g.setColor(new Color(241, 245, 249));
            g.drawLine(x, plotTop, x, plotBottom);

            String tickLabel = "#" + seq;
            g.setColor(TEXT_SECONDARY);
            g.drawString(tickLabel, x - fm.stringWidth(tickLabel) / 2, plotBottom + 18);
        }

        // Plot series (raw translucent curve + scatter dots + bold moving average + p95 reference line)
        int window = Math.max(3, Math.min(15, maxN / 12 + 2));
        Stroke rawStroke = new BasicStroke(1.15f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        Stroke trendStroke = new BasicStroke(2.75f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        Stroke dashedPercentileStroke = new BasicStroke(
                1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10.0f, new float[]{6.0f, 5.0f}, 0.0f);

        for (SingleRunResult run : suite.runs()) {
            List<RequestSample> samples = run.samples();
            if (samples.isEmpty()) {
                continue;
            }
            Color rawColor = run.aotCacheEnabled() ? ON_RAW : OFF_RAW;
            Color trendColor = run.aotCacheEnabled() ? ON_TREND : OFF_TREND;

            // Raw series polyline
            Path2D.Double rawPath = new Path2D.Double();
            for (int i = 0; i < samples.size(); i++) {
                RequestSample s = samples.get(i);
                double x = mapX(s.sequenceIndex(), maxN, plotLeft, plotW);
                double y = mapY(s.latencyMillis(), maxY, plotTop, plotH);
                if (i == 0) {
                    rawPath.moveTo(x, y);
                } else {
                    rawPath.lineTo(x, y);
                }
            }
            g.setColor(rawColor);
            g.setStroke(rawStroke);
            g.draw(rawPath);

            // Raw scatter points
            int stride = Math.max(1, samples.size() / 400);
            for (int i = 0; i < samples.size(); i += stride) {
                RequestSample s = samples.get(i);
                int cx = (int) Math.round(mapX(s.sequenceIndex(), maxN, plotLeft, plotW));
                int cy = (int) Math.round(mapY(s.latencyMillis(), maxY, plotTop, plotH));
                g.fillOval(cx - 2, cy - 2, 4, 4);
            }

            // Moving-average trendline
            double[] smoothed = LatencyStatsCalculator.trailingMovingAverage(samples, window);
            Path2D.Double trendPath = new Path2D.Double();
            for (int i = 0; i < samples.size(); i++) {
                double x = mapX(samples.get(i).sequenceIndex(), maxN, plotLeft, plotW);
                double y = mapY(smoothed[i], maxY, plotTop, plotH);
                if (i == 0) {
                    trendPath.moveTo(x, y);
                } else {
                    trendPath.lineTo(x, y);
                }
            }
            g.setColor(trendColor);
            g.setStroke(trendStroke);
            g.draw(trendPath);

            // Dashed p95 horizontal annotation line
            double p95Y = mapY(run.stats().p95Millis(), maxY, plotTop, plotH);
            g.setStroke(dashedPercentileStroke);
            g.setColor(new Color(trendColor.getRed(), trendColor.getGreen(), trendColor.getBlue(), 150));
            g.drawLine(plotLeft, (int) Math.round(p95Y), plotRight, (int) Math.round(p95Y));

            g.setFont(labelFont);
            String p95Annotation = String.format(Locale.ROOT, "%s p95 = %.2f ms",
                    run.runLabel(), run.stats().p95Millis());
            int annWidth = g.getFontMetrics().stringWidth(p95Annotation);
            int annX = run.aotCacheEnabled() ? plotRight - annWidth - 8 : plotRight - annWidth - 190;
            annX = Math.max(plotLeft + 8, annX);
            int annY = Math.max(plotTop + 14, (int) Math.round(p95Y) - 5);
            g.setColor(trendColor);
            g.drawString(p95Annotation, annX, annY);
        }

        // Crisp Axes Frame
        g.setColor(AXIS_LINE);
        g.setStroke(new BasicStroke(1.5f));
        g.drawLine(plotLeft, plotTop, plotLeft, plotBottom);
        g.drawLine(plotLeft, plotBottom, plotRight, plotBottom);

        // X-axis title
        g.setColor(TEXT_PRIMARY);
        g.setFont(axisTitleFont);
        String xTitle = "Request Sequence Index (Calls 1.." + maxN + ")";
        FontMetrics axisFm = g.getFontMetrics();
        g.drawString(xTitle, plotLeft + (plotW - axisFm.stringWidth(xTitle)) / 2, cardY + cardH - 14);

        // Rotated Y-axis title
        String yTitle = "Response Latency (ms)";
        AffineTransform saved = g.getTransform();
        g.translate(cardX + 24, plotTop + plotH / 2.0);
        g.rotate(-Math.PI / 2.0);
        g.drawString(yTitle, -axisFm.stringWidth(yTitle) / 2, 0);
        g.setTransform(saved);
    }

    private void drawLegend(Graphics2D g, BenchmarkSuiteResult suite, int startX, int y, Font font) {
        g.setFont(font);
        int cursorX = startX;
        for (SingleRunResult run : suite.runs()) {
            Color trendColor = run.aotCacheEnabled() ? ON_TREND : OFF_TREND;
            Color rawColor = run.aotCacheEnabled() ? ON_BAR : OFF_BAR;

            g.setColor(rawColor);
            g.fillOval(cursorX, y + 6, 8, 8);
            g.setColor(trendColor);
            g.setStroke(new BasicStroke(2.8f));
            g.drawLine(cursorX + 12, y + 10, cursorX + 34, y + 10);

            String text = String.format(Locale.ROOT, "%s (moving avg & raw)", run.runLabel());
            g.setColor(TEXT_PRIMARY);
            g.drawString(text, cursorX + 40, y + 14);
            cursorX += g.getFontMetrics().stringWidth(text) + 64;
        }
    }

    private static void drawCardBackground(Graphics2D g, int x, int y, int w, int h) {
        RoundRectangle2D.Double card = new RoundRectangle2D.Double(x, y, w, h, 14, 14);
        g.setColor(BG_PANEL);
        g.fill(card);
        g.setColor(BORDER_SUBTLE);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(card);
    }

    private static double mapX(int sequenceIndex, int maxN, int plotLeft, int plotW) {
        if (maxN <= 1) {
            return plotLeft + plotW / 2.0;
        }
        double frac = (double) (sequenceIndex - 1) / (maxN - 1);
        return plotLeft + Math.max(0.0, Math.min(1.0, frac)) * plotW;
    }

    private static double mapY(double latencyMs, double maxY, int plotTop, int plotH) {
        double clamped = Math.max(0.0, Math.min(maxY, latencyMs));
        double frac = clamped / maxY;
        return plotTop + (1.0 - frac) * plotH;
    }
}
