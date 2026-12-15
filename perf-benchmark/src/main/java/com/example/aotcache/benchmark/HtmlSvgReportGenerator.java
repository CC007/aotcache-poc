package com.example.aotcache.benchmark;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Generates a zero-external-dependency, self-contained HTML5 + inline vector SVG performance report
 * ({@code latency-report.html}) for both single-run ({@code true}/{@code false}) and side-by-side
 * {@code compare} ({@code AOTCache OFF} vs {@code AOTCache ON}) modes.
 */
public final class HtmlSvgReportGenerator {

    public static final String REPORT_FILENAME = "latency-report.html";

    private static final String COLOR_OFF_RAW = "#ea580c";
    private static final String COLOR_OFF_TREND = "#9a3412";
    private static final String COLOR_ON_RAW = "#0284c7";
    private static final String COLOR_ON_TREND = "#075985";

    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);

    public Path generate(BenchmarkSuiteResult suiteResult, Path outputDir) {
        Objects.requireNonNull(suiteResult, "suiteResult must not be null");
        Objects.requireNonNull(outputDir, "outputDir must not be null");
        try {
            Files.createDirectories(outputDir);
            Path htmlFile = outputDir.resolve(REPORT_FILENAME).toAbsolutePath().normalize();
            String html = renderHtml(suiteResult);
            Files.writeString(htmlFile, html, StandardCharsets.UTF_8);
            return htmlFile;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write HTML/SVG report to " + outputDir, e);
        }
    }

    public String renderHtml(BenchmarkSuiteResult suite) {
        Objects.requireNonNull(suite, "suite must not be null");
        StringBuilder sb = new StringBuilder(32_768);

        sb.append("<!DOCTYPE html>\n");
        sb.append("<html lang=\"en\">\n<head>\n");
        sb.append("  <meta charset=\"UTF-8\">\n");
        sb.append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
        sb.append("  <title>JVM Project Leyden AOTCache Performance Report (")
                .append(esc(suite.dbEngine().propertyValue().toUpperCase(Locale.ROOT)))
                .append(")</title>\n");
        appendStyles(sb);
        sb.append("</head>\n<body>\n");
        sb.append("<main class=\"container\">\n");

        appendHeader(sb, suite);
        appendTtfrSection(sb, suite);
        appendSummaryTableSection(sb, suite);
        appendPostStartupSvgSection(sb, suite);
        appendBranchBreakdownSection(sb, suite);

        sb.append("</main>\n</body>\n</html>\n");
        return sb.toString();
    }

    private static void appendStyles(StringBuilder sb) {
        sb.append("""
                  <style>
                    :root {
                      --bg: #f8fafc;
                      --card: #ffffff;
                      --border: #e2e8f0;
                      --text: #0f172a;
                      --muted: #475569;
                      --off: #ea580c;
                      --off-soft: #ffedd5;
                      --on: #0284c7;
                      --on-soft: #e0f2fe;
                      --good: #15803d;
                      --good-bg: #dcfce7;
                    }
                    * { box-sizing: border-box; }
                    body {
                      margin: 0;
                      padding: 24px;
                      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
                      background: var(--bg);
                      color: var(--text);
                      line-height: 1.5;
                    }
                    .container { max-width: 1180px; margin: 0 auto; }
                    header.hero {
                      background: linear-gradient(135deg, #0f172a 0%, #1e293b 100%);
                      color: #f8fafc;
                      padding: 24px 28px;
                      border-radius: 12px;
                      margin-bottom: 20px;
                    }
                    header.hero h1 { margin: 0 0 8px 0; font-size: 1.55rem; }
                    .meta-badges { display: flex; flex-wrap: wrap; gap: 10px; font-size: 0.85rem; color: #cbd5e1; }
                    .badge {
                      background: rgba(255, 255, 255, 0.12);
                      padding: 4px 10px;
                      border-radius: 999px;
                    }
                    section.panel {
                      background: var(--card);
                      border: 1px solid var(--border);
                      border-radius: 12px;
                      padding: 20px 24px;
                      margin-bottom: 20px;
                      box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
                    }
                    section.panel h2 { margin: 0 0 14px 0; font-size: 1.15rem; }
                    .cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(230px, 1fr)); gap: 14px; margin-bottom: 16px; }
                    .metric-card {
                      border: 1px solid var(--border);
                      border-radius: 10px;
                      padding: 14px 16px;
                      background: #fcfdff;
                    }
                    .metric-card .label { font-size: 0.8rem; text-transform: uppercase; letter-spacing: 0.04em; color: var(--muted); }
                    .metric-card .value { font-size: 1.6rem; font-weight: 700; margin-top: 4px; }
                    .metric-card .sub { font-size: 0.82rem; color: var(--muted); margin-top: 2px; }
                    .delta-pill {
                      display: inline-block;
                      padding: 2px 8px;
                      border-radius: 999px;
                      font-weight: 600;
                      font-size: 0.82rem;
                      background: var(--good-bg);
                      color: var(--good);
                    }
                    table.metrics { width: 100%; border-collapse: collapse; font-size: 0.9rem; }
                    table.metrics th, table.metrics td {
                      padding: 9px 12px;
                      border-bottom: 1px solid var(--border);
                      text-align: right;
                    }
                    table.metrics th:first-child, table.metrics td:first-child { text-align: left; }
                    table.metrics thead th { background: #f1f5f9; font-weight: 600; color: #334155; }
                    .svg-wrap { width: 100%; overflow-x: auto; }
                    svg.chart { width: 100%; height: auto; display: block; background: #ffffff; border-radius: 8px; }
                    .flags-box {
                      margin-top: 12px;
                      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
                      font-size: 0.78rem;
                      color: var(--muted);
                      background: #f8fafc;
                      padding: 10px 12px;
                      border-radius: 8px;
                      border: 1px solid var(--border);
                    }
                  </style>
                """);
    }

    private static void appendHeader(StringBuilder sb, BenchmarkSuiteResult suite) {
        sb.append("<header class=\"hero\">\n");
        sb.append("  <h1>Project Leyden AOTCache Cold-Start &amp; Post-Startup Latency Report</h1>\n");
        sb.append("  <div class=\"meta-badges\">\n");
        sb.append("    <span class=\"badge\">Mode: <strong>")
                .append(esc(suite.aotMode().cliValue().toUpperCase(Locale.ROOT)))
                .append("</strong></span>\n");
        sb.append("    <span class=\"badge\">DB Engine: <strong>")
                .append(esc(suite.dbEngine().propertyValue().toUpperCase(Locale.ROOT)))
                .append("</strong></span>\n");
        sb.append("    <span class=\"badge\">Requests/Run: <strong>")
                .append(suite.requestCount())
                .append("</strong></span>\n");
        sb.append("    <span class=\"badge\">Seed: <strong>")
                .append(suite.seed())
                .append("</strong></span>\n");
        sb.append("    <span class=\"badge\">JVM: <strong>")
                .append(esc(suite.benchmarkJvmVersion()))
                .append("</strong></span>\n");
        sb.append("    <span class=\"badge\">Generated: ")
                .append(esc(TS_FMT.format(suite.generatedAt())))
                .append("</span>\n");
        sb.append("  </div>\n");
        sb.append("</header>\n");
    }

    private static void appendTtfrSection(StringBuilder sb, BenchmarkSuiteResult suite) {
        sb.append("<section class=\"panel\" id=\"ttfr-section\">\n");
        sb.append("  <h2>Cold-Start Time-Until-First-Response (TTFR)</h2>\n");
        sb.append("  <div class=\"cards\">\n");

        for (SingleRunResult run : suite.runs()) {
            String accent = run.aotCacheEnabled() ? "var(--on)" : "var(--off)";
            sb.append("    <div class=\"metric-card\" style=\"border-top: 4px solid ").append(accent).append(";\">\n");
            sb.append("      <div class=\"label\">").append(esc(run.runLabel())).append(" TTFR</div>\n");
            sb.append("      <div class=\"value\">").append(fmtMs(run.ttfrMillis())).append(" ms</div>\n");
            sb.append("      <div class=\"sub\">")
                    .append(String.format(Locale.ROOT, "%.0f us | %d readiness probes", run.ttfrMicros(), run.probeAttempts()))
                    .append("</div>\n");
            sb.append("    </div>\n");
        }

        if (suite.isComparison()) {
            ComparisonSummary cmp = suite.comparison();
            sb.append("    <div class=\"metric-card\" style=\"border-top: 4px solid var(--good);\">\n");
            sb.append("      <div class=\"label\">AOTCache Cold-Start Speedup</div>\n");
            sb.append("      <div class=\"value\">")
                    .append(String.format(Locale.ROOT, "%.2fx", cmp.ttfrSpeedupFactor()))
                    .append("</div>\n");
            sb.append("      <div class=\"sub\"><span class=\"delta-pill\">")
                    .append(fmtSignedPct(-cmp.ttfrReductionPercent()))
                    .append(" (")
                    .append(String.format(Locale.ROOT, "%+.2f ms", -cmp.ttfrDeltaMillis()))
                    .append(")</span></div>\n");
            sb.append("    </div>\n");
        }
        sb.append("  </div>\n");

        // Embedded vector SVG horizontal TTFR bar chart
        appendTtfrSvgBarChart(sb, suite);

        sb.append("  <div class=\"flags-box\">\n");
        for (SingleRunResult run : suite.runs()) {
            String flags = run.jvmAotFlags().isEmpty() ? "(none — standard JIT cold start)" : String.join(" ", run.jvmAotFlags());
            sb.append("    <div><strong>").append(esc(run.runLabel())).append(" JVM AOT Flags:</strong> ")
                    .append(esc(flags)).append("</div>\n");
        }
        sb.append("  </div>\n");
        sb.append("</section>\n");
    }

    private static void appendTtfrSvgBarChart(StringBuilder sb, BenchmarkSuiteResult suite) {
        List<SingleRunResult> runs = suite.runs();
        double maxTtfr = runs.stream().mapToDouble(SingleRunResult::ttfrMillis).max().orElse(1.0);
        if (maxTtfr <= 0.0) {
            maxTtfr = 1.0;
        }
        int svgWidth = 960;
        int rowHeight = 46;
        int svgHeight = 36 + runs.size() * rowHeight;
        int labelColWidth = 170;
        int maxBarWidth = 610;

        sb.append("  <div class=\"svg-wrap\">\n");
        sb.append("    <svg class=\"chart\" id=\"ttfr-svg-chart\" viewBox=\"0 0 ")
                .append(svgWidth).append(' ').append(svgHeight)
                .append("\" role=\"img\" aria-label=\"Cold-Start TTFR Comparison Bar Chart\">\n");

        for (int i = 0; i < runs.size(); i++) {
            SingleRunResult run = runs.get(i);
            int y = 20 + i * rowHeight;
            double ratio = Math.max(0.015, run.ttfrMillis() / maxTtfr);
            double barW = ratio * maxBarWidth;
            String color = run.aotCacheEnabled() ? COLOR_ON_RAW : COLOR_OFF_RAW;

            sb.append("      <text x=\"12\" y=\"").append(y + 20)
                    .append("\" fill=\"#0f172a\" font-size=\"13\" font-weight=\"600\">")
                    .append(esc(run.runLabel()))
                    .append("</text>\n");
            sb.append("      <rect x=\"").append(labelColWidth)
                    .append("\" y=\"").append(y + 4)
                    .append("\" width=\"").append(maxBarWidth)
                    .append("\" height=\"24\" rx=\"5\" fill=\"#f1f5f9\" />\n");
            sb.append("      <rect x=\"").append(labelColWidth)
                    .append("\" y=\"").append(y + 4)
                    .append("\" width=\"").append(String.format(Locale.ROOT, "%.1f", barW))
                    .append("\" height=\"24\" rx=\"5\" fill=\"").append(color).append("\" />\n");
            sb.append("      <text x=\"").append(String.format(Locale.ROOT, "%.1f", labelColWidth + barW + 10))
                    .append("\" y=\"").append(y + 20)
                    .append("\" fill=\"#0f172a\" font-size=\"12.5\" font-weight=\"600\">")
                    .append(fmtMs(run.ttfrMillis())).append(" ms</text>\n");
        }
        sb.append("    </svg>\n");
        sb.append("  </div>\n");
    }

    private static void appendSummaryTableSection(StringBuilder sb, BenchmarkSuiteResult suite) {
        sb.append("<section class=\"panel\" id=\"percentiles-section\">\n");
        sb.append("  <h2>Startup &amp; Post-Startup Latency Percentiles</h2>\n");
        sb.append("  <table class=\"metrics\">\n");
        sb.append("    <thead>\n      <tr>\n");
        sb.append("        <th>Metric</th>\n");
        for (SingleRunResult run : suite.runs()) {
            sb.append("        <th>").append(esc(run.runLabel())).append("</th>\n");
        }
        if (suite.isComparison()) {
            sb.append("        <th>AOTCache Delta / Speedup</th>\n");
        }
        sb.append("      </tr>\n    </thead>\n    <tbody>\n");

        ComparisonSummary cmp = suite.comparison();
        appendMetricRow(sb, "Cold-Start TTFR (ms)", suite,
                r -> fmtMs(r.ttfrMillis()) + " ms",
                cmp == null ? null : String.format(Locale.ROOT, "%s (%.2fx)",
                        fmtReductionBadge(cmp.ttfrReductionPercent()), cmp.ttfrSpeedupFactor()));
        appendMetricRow(sb, "Min Latency (ms)", suite,
                r -> fmtMs(r.stats().minMillis()) + " ms",
                cmp == null ? null : "—");
        appendMetricRow(sb, "Mean Latency (ms)", suite,
                r -> fmtMs(r.stats().meanMillis()) + " ms",
                cmp == null ? null : fmtReductionBadge(cmp.meanReductionPercent()));
        appendMetricRow(sb, "Median / p50 (ms)", suite,
                r -> fmtMs(r.stats().p50Millis()) + " ms",
                cmp == null ? null : fmtReductionBadge(cmp.p50ReductionPercent()));
        appendMetricRow(sb, "p90 Latency (ms)", suite,
                r -> fmtMs(r.stats().p90Millis()) + " ms",
                cmp == null ? null : fmtReductionBadge(cmp.p90ReductionPercent()));
        appendMetricRow(sb, "p95 Latency (ms)", suite,
                r -> fmtMs(r.stats().p95Millis()) + " ms",
                cmp == null ? null : fmtReductionBadge(cmp.p95ReductionPercent()));
        appendMetricRow(sb, "p99 Latency (ms)", suite,
                r -> fmtMs(r.stats().p99Millis()) + " ms",
                cmp == null ? null : fmtReductionBadge(cmp.p99ReductionPercent()));
        appendMetricRow(sb, "Max Latency (ms)", suite,
                r -> fmtMs(r.stats().maxMillis()) + " ms",
                cmp == null ? null : "—");
        appendMetricRow(sb, "Throughput (req/s)", suite,
                r -> String.format(Locale.ROOT, "%.1f req/s", r.stats().throughputRequestsPerSec()),
                cmp == null ? null : String.format(Locale.ROOT, "%+.1f%%", cmp.throughputGainPercent()));

        sb.append("    </tbody>\n  </table>\n");
        sb.append("</section>\n");
    }

    private static void appendMetricRow(
            StringBuilder sb,
            String metricName,
            BenchmarkSuiteResult suite,
            java.util.function.Function<SingleRunResult, String> extractor,
            String deltaCol
    ) {
        sb.append("      <tr>\n");
        sb.append("        <td><strong>").append(esc(metricName)).append("</strong></td>\n");
        for (SingleRunResult run : suite.runs()) {
            sb.append("        <td>").append(esc(extractor.apply(run))).append("</td>\n");
        }
        if (suite.isComparison()) {
            sb.append("        <td>").append(esc(deltaCol == null ? "" : deltaCol)).append("</td>\n");
        }
        sb.append("      </tr>\n");
    }

    private static void appendPostStartupSvgSection(StringBuilder sb, BenchmarkSuiteResult suite) {
        sb.append("<section class=\"panel\" id=\"latency-curve-section\">\n");
        sb.append("  <h2>Post-Startup Request Latency Curve (Calls 1..").append(suite.requestCount())
                .append(" + Moving Average Trendline)</h2>\n");
        sb.append("  <div class=\"svg-wrap\">\n");

        int svgW = 1040;
        int svgH = 440;
        int padLeft = 72;
        int padRight = 32;
        int padTop = 44;
        int padBottom = 56;
        int plotW = svgW - padLeft - padRight;
        int plotH = svgH - padTop - padBottom;

        int maxN = suite.runs().stream()
                .mapToInt(r -> r.samples().size())
                .max()
                .orElse(1);
        maxN = Math.max(1, maxN);

        // Cap Y-axis gracefully so extreme call-1 warm-up spikes remain legible alongside steady-state curve
        double rawMaxY = suite.runs().stream()
                .flatMap(r -> r.samples().stream())
                .mapToDouble(RequestSample::latencyMillis)
                .max()
                .orElse(10.0);
        double maxY = niceAxisUpper(Math.max(1.0, rawMaxY * 1.08));

        sb.append("    <svg class=\"chart\" id=\"post-startup-latency-svg\" viewBox=\"0 0 ")
                .append(svgW).append(' ').append(svgH)
                .append("\" role=\"img\" aria-label=\"Post-Startup Request Latency Graph\">\n");

        // Legend at top
        int legendX = padLeft;
        for (SingleRunResult run : suite.runs()) {
            String rawColor = run.aotCacheEnabled() ? COLOR_ON_RAW : COLOR_OFF_RAW;
            String trendColor = run.aotCacheEnabled() ? COLOR_ON_TREND : COLOR_OFF_TREND;
            sb.append("      <circle cx=\"").append(legendX + 6).append("\" cy=\"20\" r=\"4.5\" fill=\"")
                    .append(rawColor).append("\" opacity=\"0.75\" />\n");
            sb.append("      <line x1=\"").append(legendX + 16).append("\" y1=\"20\" x2=\"")
                    .append(legendX + 38).append("\" y2=\"20\" stroke=\"").append(trendColor)
                    .append("\" stroke-width=\"2.6\" />\n");
            sb.append("      <text x=\"").append(legendX + 44)
                    .append("\" y=\"24\" fill=\"#0f172a\" font-size=\"12.5\" font-weight=\"600\">")
                    .append(esc(run.runLabel()))
                    .append(" (raw &amp; moving avg — p50=")
                    .append(fmtMs(run.stats().p50Millis()))
                    .append(" ms, p95=")
                    .append(fmtMs(run.stats().p95Millis()))
                    .append(" ms)</text>\n");
            legendX += 460;
        }

        // Horizontal Y gridlines & labels
        int yTicks = 5;
        for (int t = 0; t <= yTicks; t++) {
            double frac = (double) t / yTicks;
            double val = maxY * (1.0 - frac);
            double y = padTop + frac * plotH;
            sb.append("      <line x1=\"").append(padLeft)
                    .append("\" y1=\"").append(fmtCoord(y))
                    .append("\" x2=\"").append(padLeft + plotW)
                    .append("\" y2=\"").append(fmtCoord(y))
                    .append("\" stroke=\"#e2e8f0\" stroke-width=\"1\" />\n");
            sb.append("      <text x=\"").append(padLeft - 10)
                    .append("\" y=\"").append(fmtCoord(y + 4))
                    .append("\" text-anchor=\"end\" fill=\"#475569\" font-size=\"11.5\">")
                    .append(fmtMs(val)).append("</text>\n");
        }

        // Vertical X gridlines & labels
        int xTicks = Math.min(maxN, 6);
        for (int t = 0; t <= xTicks; t++) {
            int seq = maxN == 1 ? 1 : (int) Math.round(1 + ((double) t / xTicks) * (maxN - 1));
            double x = mapX(seq, maxN, padLeft, plotW);
            sb.append("      <line x1=\"").append(fmtCoord(x))
                    .append("\" y1=\"").append(padTop)
                    .append("\" x2=\"").append(fmtCoord(x))
                    .append("\" y2=\"").append(padTop + plotH)
                    .append("\" stroke=\"#f1f5f9\" stroke-width=\"1\" />\n");
            sb.append("      <text x=\"").append(fmtCoord(x))
                    .append("\" y=\"").append(padTop + plotH + 20)
                    .append("\" text-anchor=\"middle\" fill=\"#475569\" font-size=\"11.5\">#")
                    .append(seq).append("</text>\n");
        }

        // Axes frame
        sb.append("      <line x1=\"").append(padLeft).append("\" y1=\"").append(padTop)
                .append("\" x2=\"").append(padLeft).append("\" y2=\"").append(padTop + plotH)
                .append("\" stroke=\"#64748b\" stroke-width=\"1.4\" />\n");
        sb.append("      <line x1=\"").append(padLeft).append("\" y1=\"").append(padTop + plotH)
                .append("\" x2=\"").append(padLeft + plotW).append("\" y2=\"").append(padTop + plotH)
                .append("\" stroke=\"#64748b\" stroke-width=\"1.4\" />\n");

        // Axis titles
        sb.append("      <text x=\"").append(padLeft + plotW / 2)
                .append("\" y=\"").append(svgH - 12)
                .append("\" text-anchor=\"middle\" fill=\"#334155\" font-size=\"12.5\" font-weight=\"600\">")
                .append("Post-Startup HTTP Request Sequence Index (1..").append(maxN).append(")</text>\n");
        sb.append("      <text transform=\"translate(18,").append(padTop + plotH / 2)
                .append(") rotate(-90)\" text-anchor=\"middle\" fill=\"#334155\" font-size=\"12.5\" font-weight=\"600\">")
                .append("Response Latency (ms)</text>\n");

        // Plot raw polyline + scatter points + smoothed moving-average path for each run
        int window = Math.max(3, Math.min(15, maxN / 12 + 2));
        for (SingleRunResult run : suite.runs()) {
            List<RequestSample> samples = run.samples();
            if (samples.isEmpty()) {
                continue;
            }
            String rawColor = run.aotCacheEnabled() ? COLOR_ON_RAW : COLOR_OFF_RAW;
            String trendColor = run.aotCacheEnabled() ? COLOR_ON_TREND : COLOR_OFF_TREND;

            // Raw series path
            StringBuilder rawPath = new StringBuilder(samples.size() * 18);
            for (int i = 0; i < samples.size(); i++) {
                RequestSample s = samples.get(i);
                double x = mapX(s.sequenceIndex(), maxN, padLeft, plotW);
                double y = mapY(s.latencyMillis(), maxY, padTop, plotH);
                rawPath.append(i == 0 ? 'M' : 'L').append(fmtCoord(x)).append(',').append(fmtCoord(y)).append(' ');
            }
            sb.append("      <path class=\"raw-series\" data-series=\"")
                    .append(esc(run.runLabel()))
                    .append("\" d=\"").append(rawPath.toString().trim())
                    .append("\" fill=\"none\" stroke=\"").append(rawColor)
                    .append("\" stroke-width=\"1.1\" stroke-opacity=\"0.42\" />\n");

            // Scatter points (subsampled if > 400 to keep DOM light)
            int stride = Math.max(1, samples.size() / 350);
            for (int i = 0; i < samples.size(); i += stride) {
                RequestSample s = samples.get(i);
                double x = mapX(s.sequenceIndex(), maxN, padLeft, plotW);
                double y = mapY(s.latencyMillis(), maxY, padTop, plotH);
                sb.append("      <circle cx=\"").append(fmtCoord(x))
                        .append("\" cy=\"").append(fmtCoord(y))
                        .append("\" r=\"2.1\" fill=\"").append(rawColor)
                        .append("\" fill-opacity=\"0.55\" />\n");
            }

            // Moving average trendline path
            double[] smoothed = LatencyStatsCalculator.trailingMovingAverage(samples, window);
            StringBuilder trendPath = new StringBuilder(samples.size() * 18);
            for (int i = 0; i < samples.size(); i++) {
                double x = mapX(samples.get(i).sequenceIndex(), maxN, padLeft, plotW);
                double y = mapY(smoothed[i], maxY, padTop, plotH);
                trendPath.append(i == 0 ? 'M' : 'L').append(fmtCoord(x)).append(',').append(fmtCoord(y)).append(' ');
            }
            sb.append("      <path class=\"moving-average-series\" data-series=\"")
                    .append(esc(run.runLabel()))
                    .append("\" d=\"").append(trendPath.toString().trim())
                    .append("\" fill=\"none\" stroke=\"").append(trendColor)
                    .append("\" stroke-width=\"2.6\" stroke-linecap=\"round\" stroke-linejoin=\"round\" />\n");
        }

        sb.append("    </svg>\n");
        sb.append("  </div>\n");
        sb.append("</section>\n");
    }

    private static void appendBranchBreakdownSection(StringBuilder sb, BenchmarkSuiteResult suite) {
        sb.append("<section class=\"panel\" id=\"branch-breakdown-section\">\n");
        sb.append("  <h2>Execution Branch Coverage &amp; Request Distribution</h2>\n");
        sb.append("  <table class=\"metrics\">\n");
        sb.append("    <thead>\n      <tr>\n");
        sb.append("        <th>Execution Branch</th>\n");
        sb.append("        <th>Category</th>\n");
        for (SingleRunResult run : suite.runs()) {
            sb.append("        <th>").append(esc(run.runLabel())).append(" Count</th>\n");
        }
        sb.append("      </tr>\n    </thead>\n    <tbody>\n");

        for (ExecutionBranch branch : ExecutionBranch.values()) {
            BranchCategory cat = branch.category();
            sb.append("      <tr>\n");
            sb.append("        <td><code>").append(branch.name()).append("</code></td>\n");
            sb.append("        <td>").append(cat.name()).append("</td>\n");
            for (SingleRunResult run : suite.runs()) {
                Map<ExecutionBranch, Long> counts = run.stats().branchCounts();
                long c = counts.getOrDefault(branch, 0L);
                sb.append("        <td>").append(c).append("</td>\n");
            }
            sb.append("      </tr>\n");
        }

        sb.append("    </tbody>\n  </table>\n");
        sb.append("</section>\n");
    }

    private static double mapX(int sequenceIndex, int maxN, int padLeft, int plotW) {
        if (maxN <= 1) {
            return padLeft + plotW / 2.0;
        }
        double frac = (double) (sequenceIndex - 1) / (maxN - 1);
        return padLeft + Math.max(0.0, Math.min(1.0, frac)) * plotW;
    }

    private static double mapY(double latencyMs, double maxY, int padTop, int plotH) {
        double clamped = Math.max(0.0, Math.min(maxY, latencyMs));
        double frac = clamped / maxY;
        return padTop + (1.0 - frac) * plotH;
    }

    static double niceAxisUpper(double rawMax) {
        if (rawMax <= 0.0 || !Double.isFinite(rawMax)) {
            return 10.0;
        }
        double exp = Math.pow(10.0, Math.floor(Math.log10(rawMax)));
        double norm = rawMax / exp;
        double niceNorm;
        if (norm <= 1.0) {
            niceNorm = 1.0;
        } else if (norm <= 2.0) {
            niceNorm = 2.0;
        } else if (norm <= 5.0) {
            niceNorm = 5.0;
        } else {
            niceNorm = 10.0;
        }
        return niceNorm * exp;
    }

    private static String fmtMs(double ms) {
        return String.format(Locale.ROOT, "%.2f", ms);
    }

    private static String fmtCoord(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static String fmtSignedPct(double pct) {
        return String.format(Locale.ROOT, "%+.1f%%", pct);
    }

    private static String fmtReductionBadge(double reductionPct) {
        // Positive reductionPct means cached latency is lower by reductionPct%
        return String.format(Locale.ROOT, "%+.1f%% latency", -reductionPct);
    }

    private static String esc(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
