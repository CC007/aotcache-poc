package com.example.aotcache.benchmark;

import com.example.aotcache.contract.ExecutionBranch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.example.aotcache.benchmark.BenchmarkReportRenderer.HTML_FILENAME;
import static com.example.aotcache.benchmark.BenchmarkReportRenderer.SVG_FILENAME;
import static org.assertj.core.api.Assertions.assertThat;

class BenchmarkReportRendererTest {
    private static final Instant START = Instant.parse("2026-06-01T12:00:00Z");
    private static final ExecutionBranch BRANCH = ExecutionBranch.CATALOG_FAST_HOT_LIST;

    @Test
    void singleModeReportIncludesLabeledMeasurementsAndRawFiles(@TempDir Path directory) throws Exception {
        var suite = suite(AotMode.FALSE, List.of(run("baseline", false, List.of(sample(0, 200, BRANCH)))));
        var artifacts = new BenchmarkDataExporter().export(suite, directory);
        var html = Files.readString(directory.resolve(HTML_FILENAME));
        var svg = Files.readString(directory.resolve(SVG_FILENAME));

        assertThat(html).contains("TTFR (ms)", "Response latency (ms)", "baseline (cache off)",
                "href=\"metrics.csv\"", "href=\"summary.json\"", "href=\"report.svg\"")
                .contains(svg).doesNotContain("<script", "<link", "src=\"http", "url(");
        assertThat(svg).contains("baseline (cache off) response latency", "100.000 ms", "5.000 ms");
        assertThat(artifacts.metricsCsv()).exists();
        assertThat(artifacts.summaryJson()).exists();
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(svg)));
        assertThat(document.getDocumentElement().getNodeName()).isEqualTo("svg");
    }

    @Test
    void comparisonOverlaysBothModesOnSharedAxes() {
        var suite = suite(AotMode.COMPARE, List.of(
                run("baseline", false, List.of(sample(0, 200, BRANCH), sample(1, 200, BRANCH))),
                run("cached", true, List.of(sample(0, 200, BRANCH), sample(1, 200, BRANCH)))));

        var svg = BenchmarkReportRenderer.renderSvg(suite);

        assertThat(svg).contains("class=\"series off\"", "class=\"series on\"",
                "baseline (cache off) response latency", "cached (cache on) response latency",
                "Request sequence index (0–1)");
    }

    @Test
    void emptySuiteAndRunHaveExplicitEmptyStates(@TempDir Path directory) throws Exception {
        var empty = suite(AotMode.FALSE, List.of());
        assertThat(BenchmarkReportRenderer.renderSvg(empty)).contains("No runs available", "No response latency samples");

        BenchmarkReportRenderer.write(suite(AotMode.TRUE, List.of(run("cached", true, List.of()))), directory);
        assertThat(Files.readString(directory.resolve(HTML_FILENAME)))
                .contains("cached (cache on)", "No response latency samples", "Unavailable");
    }

    @Test
    void unexpectedStatusAndMissingBranchAreVisibleAndEscaped(@TempDir Path directory) throws Exception {
        var failed = new RequestSample(3, BRANCH, null, BRANCH.category(), "GET", "/<unsafe>&\"", 503, 200,
                5_000_000L, 5.0, 5.0, 105.0);
        var suite = suite(AotMode.FALSE, List.of(run("<failed>", false, List.of(failed))));

        BenchmarkReportRenderer.write(suite, directory);
        var html = Files.readString(directory.resolve(HTML_FILENAME));
        assertThat(html).contains("&lt;failed&gt; (cache off)", "/&lt;unsafe&gt;&amp;&quot;",
                "HTTP 503 (expected 200)", "observed branch null", "class=\"failure\"", "unexpected response")
                .doesNotContain("<failed>", "/<unsafe>");
    }

    private static BenchmarkSuiteResult suite(AotMode mode, List<BenchmarkRunResult> runs) {
        return new BenchmarkSuiteResult(mode, START, 2, 42, 2, runs, null);
    }

    private static BenchmarkRunResult run(String label, boolean cached, List<RequestSample> samples) {
        return new BenchmarkRunResult(label, cached, START, 100_000_000L, 100.0, 1, 2, null,
                LatencyStatsCalculator.calculateFromSamples(samples), List.of(), Map.of(), samples);
    }

    private static RequestSample sample(int index, int status, ExecutionBranch observed) {
        return new RequestSample(index, BRANCH, observed, BRANCH.category(), "GET", "/catalog", status, 200,
                5_000_000L, 5.0, 5.0, 105.0);
    }
}
