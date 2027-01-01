package com.example.aotcache.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static com.example.aotcache.benchmark.BenchmarkDataExporter.METRICS_CSV_FILENAME;
import static com.example.aotcache.benchmark.BenchmarkDataExporter.SUMMARY_JSON_FILENAME;
import static java.util.Objects.requireNonNull;

/** Renders portable visualizations without scripts or external assets. */
public enum BenchmarkReportRenderer {
    ; // no instance

    public static final String HTML_FILENAME = "report.html";
    public static final String SVG_FILENAME = "report.svg";

    public static void write(BenchmarkSuiteResult suite, Path reportDir) throws IOException {
        requireNonNull(suite, "suite");
        requireNonNull(reportDir, "reportDir");
        Files.createDirectories(reportDir);
        var svg = renderSvg(suite);
        Files.writeString(reportDir.resolve(SVG_FILENAME), svg, StandardCharsets.UTF_8);
        Files.writeString(reportDir.resolve(HTML_FILENAME), renderHtml(suite, svg), StandardCharsets.UTF_8);
    }

    static String renderSvg(BenchmarkSuiteResult suite) {
        requireNonNull(suite, "suite");
        var runs = suite.runs();
        var height = 450 + runs.size() * 45;
        var chartTop = 185 + runs.size() * 45;
        var chartBottom = chartTop + 190;
        var maxTtfr = runs.stream().mapToDouble(BenchmarkRunResult::ttfrMillis)
                .filter(BenchmarkReportRenderer::validValue).max().orElse(0.0);
        var maxLatency = runs.stream().flatMap(run -> run.samples().stream())
                .mapToDouble(RequestSample::latencyMillis).filter(BenchmarkReportRenderer::validValue).max().orElse(0.0);
        var maxIndex = runs.stream().flatMap(run -> run.samples().stream())
                .mapToInt(RequestSample::sequenceIndex).max().orElse(0);
        var svg = new StringBuilder();
        svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 900 ")
                .append(height).append("\" role=\"img\" aria-labelledby=\"chart-title chart-desc\">\n")
                .append("<title id=\"chart-title\">TTFR and response latency</title>\n")
                .append("<desc id=\"chart-desc\">TTFR by run and response latency by request index. Crosses mark unexpected responses.</desc>\n")
                .append("<style>text{font:14px sans-serif;fill:#172033}.heading{font-weight:bold;font-size:18px}.axis{stroke:#596579;stroke-width:1}.off{stroke:#175cd3;fill:#175cd3}.on{stroke:#b54708;fill:#b54708}.series{fill:none;stroke-width:2}.failure{stroke:#b42318;stroke-width:3}.note{font-size:12px}</style>\n")
                .append("<rect width=\"100%\" height=\"100%\" fill=\"white\"/>\n")
                .append("<text class=\"heading\" x=\"25\" y=\"30\">TTFR (ms)</text>\n");
        if (runs.isEmpty()) {
            svg.append("<text x=\"25\" y=\"65\">No runs available</text>\n");
        }
        for (var i = 0; i < runs.size(); i++) {
            var run = runs.get(i);
            var y = 55 + i * 45;
            var label = label(run);
            svg.append("<text x=\"25\" y=\"").append(y + 15).append("\">").append(escape(label)).append("</text>\n");
            if (validValue(run.ttfrMillis())) {
                var width = maxTtfr > 0 ? 420 * (run.ttfrMillis() / maxTtfr) : 0;
                svg.append("<rect class=\"").append(modeClass(run)).append("\" x=\"280\" y=\"").append(y)
                        .append("\" width=\"").append(number(width)).append("\" height=\"20\"/>")
                        .append("<text x=\"715\" y=\"").append(y + 15).append("\">")
                        .append(number(run.ttfrMillis())).append(" ms</text>\n");
            } else {
                svg.append("<text x=\"280\" y=\"").append(y + 15).append("\">Unavailable</text>\n");
            }
        }
        svg.append("<text class=\"heading\" x=\"25\" y=\"").append(chartTop - 65)
                .append("\">Response latency (ms)</text>\n")
                .append("<text class=\"note\" x=\"25\" y=\"").append(chartTop - 43)
                .append("\">Blue: cache off; orange: cache on; red cross: unexpected response</text>\n")
                .append("<path class=\"axis\" d=\"M 80 ").append(chartTop).append(" V ").append(chartBottom)
                .append(" H 840\" fill=\"none\"/>\n")
                .append("<text x=\"10\" y=\"").append(chartTop + 5).append("\">").append(number(maxLatency)).append(" ms</text>\n")
                .append("<text x=\"50\" y=\"").append(chartBottom + 5).append("\">0</text>\n")
                .append("<text x=\"350\" y=\"").append(chartBottom + 35).append("\">Request sequence index (0–")
                .append(maxIndex).append(")</text>\n");
        var anySamples = false;
        for (var run : runs) {
            var points = new StringBuilder();
            for (var sample : run.samples()) {
                if (!validValue(sample.latencyMillis())) {
                    continue;
                }
                anySamples = true;
                var x = 80 + (maxIndex > 0 ? 760.0 * sample.sequenceIndex() / maxIndex : 0);
                var y = chartBottom - (maxLatency > 0 ? 190 * (sample.latencyMillis() / maxLatency) : 0);
                points.append(number(x)).append(',').append(number(y)).append(' ');
            }
            if (!points.isEmpty()) {
                svg.append("<polyline class=\"series ").append(modeClass(run)).append("\" points=\"")
                        .append(points).append("\"><title>").append(escape(label(run)))
                        .append(" response latency</title></polyline>\n");
            }
            for (var sample : run.samples()) {
                if (!validValue(sample.latencyMillis())) {
                    continue;
                }
                var x = 80 + (maxIndex > 0 ? 760.0 * sample.sequenceIndex() / maxIndex : 0);
                var y = chartBottom - (maxLatency > 0 ? 190 * (sample.latencyMillis() / maxLatency) : 0);
                var failed = failed(sample);
                svg.append("<circle class=\"").append(modeClass(run)).append("\" cx=\"").append(number(x))
                        .append("\" cy=\"").append(number(y)).append("\" r=\"3\"><title>")
                        .append(escape(label(run))).append(" request ").append(sample.sequenceIndex()).append(": ")
                        .append(number(sample.latencyMillis())).append(" ms; HTTP ").append(sample.httpStatus())
                        .append(" (expected ").append(sample.expectedHttpStatus()).append(")")
                        .append(failed ? "; unexpected response" : "").append("</title></circle>\n");
                if (failed) {
                    svg.append("<path class=\"failure\" d=\"M ").append(number(x - 5)).append(' ').append(number(y - 5))
                            .append(" l 10 10 m -10 0 l 10 -10\"/>");
                }
            }
        }
        if (!anySamples) {
            svg.append("<text x=\"320\" y=\"").append(chartTop + 90).append("\">No response latency samples</text>\n");
        }
        return svg.append("</svg>\n").toString();
    }

    private static String renderHtml(BenchmarkSuiteResult suite, String svg) {
        var html = new StringBuilder("<!doctype html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>Benchmark report</title><style>body{font:16px sans-serif;color:#172033;max-width:1000px;margin:2em auto;padding:0 1em}svg{width:100%;height:auto;border:1px solid #d0d5dd}table{border-collapse:collapse;width:100%}td,th{border:1px solid #d0d5dd;padding:.5em;text-align:left}th{background:#f2f4f7}</style></head><body>\n");
        html.append("<h1>Benchmark report</h1><p>Mode: ").append(escape(suite.mode().propertyValue()))
                .append("; generated: ").append(escape(suite.generatedAt().toString())).append("; requests: ")
                .append(suite.requestCount()).append("; seed: ").append(suite.seed()).append(".</p>\n")
                .append(svg).append("<h2>Run summary</h2><table><thead><tr><th>Run</th><th>TTFR (ms)</th><th>Requests</th><th>Unexpected responses</th><th>Mean latency (ms)</th><th>p95 latency (ms)</th></tr></thead><tbody>\n");
        for (var run : suite.runs()) {
            var failures = run.samples().stream().filter(BenchmarkReportRenderer::failed).count();
            html.append("<tr><td>").append(escape(label(run))).append("</td><td>").append(display(run.ttfrMillis()))
                    .append("</td><td>").append(run.samples().size()).append("</td><td>").append(failures)
                    .append("</td><td>").append(run.samples().isEmpty() ? "Unavailable" : display(run.latencyStats().meanMillis()))
                    .append("</td><td>").append(run.samples().isEmpty() ? "Unavailable" : display(run.latencyStats().p95Millis()))
                    .append("</td></tr>\n");
        }
        html.append("</tbody></table><h2>Unexpected responses</h2>\n");
        var failures = 0;
        for (var run : suite.runs()) {
            for (var sample : run.samples()) {
                if (failed(sample)) {
                    failures++;
                    html.append("<p>").append(escape(label(run))).append(" request ").append(sample.sequenceIndex())
                            .append(" ").append(escape(sample.httpMethod())).append(" ").append(escape(sample.requestPath()))
                            .append(": HTTP ").append(sample.httpStatus()).append(" (expected ").append(sample.expectedHttpStatus())
                            .append("); observed branch ").append(escape(String.valueOf(sample.observedBranch())))
                            .append(" (expected ").append(escape(sample.expectedBranch().name())).append(").</p>\n");
                }
            }
        }
        if (failures == 0) {
            html.append("<p>No unexpected responses recorded.</p>\n");
        }
        return html.append("<h2>Data files</h2><p><a href=\"").append(METRICS_CSV_FILENAME)
                .append("\">Raw CSV measurements</a> · <a href=\"").append(SUMMARY_JSON_FILENAME)
                .append("\">JSON summary and measurements</a> · <a href=\"").append(SVG_FILENAME)
                .append("\">Standalone SVG</a></p><p>These are demo measurements, not production capacity claims.</p></body></html>\n").toString();
    }

    private static boolean failed(RequestSample sample) {
        return sample.httpStatus() != sample.expectedHttpStatus() || sample.observedBranch() != sample.expectedBranch();
    }

    private static String label(BenchmarkRunResult run) {
        return run.runLabel() + (run.aotCacheEnabled() ? " (cache on)" : " (cache off)");
    }

    private static String modeClass(BenchmarkRunResult run) {
        return run.aotCacheEnabled() ? "on" : "off";
    }

    private static boolean validValue(double value) {
        return Double.isFinite(value) && value >= 0;
    }

    private static String display(double value) {
        return validValue(value) ? number(value) : "Unavailable";
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
