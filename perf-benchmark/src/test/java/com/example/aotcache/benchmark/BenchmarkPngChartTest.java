package com.example.aotcache.benchmark;

import com.example.aotcache.contract.ExecutionBranch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

import static com.example.aotcache.benchmark.BenchmarkPngChart.BASELINE;
import static com.example.aotcache.benchmark.BenchmarkPngChart.CACHE;
import static com.example.aotcache.benchmark.BenchmarkPngChart.HEIGHT;
import static com.example.aotcache.benchmark.BenchmarkPngChart.WIDTH;
import static org.assertj.core.api.Assertions.assertThat;

class BenchmarkPngChartTest {
    @TempDir
    Path tempDir;

    @Test
    void singleModeProducesReadablePngWithMeasurements() throws Exception {
        var suite = suite(AotMode.FALSE, List.of(run(false, 100, List.of(sample(0, 10, true)))));
        var path = tempDir.resolve("nested/chart.png");
        BenchmarkPngChart.write(suite, path);

        assertThat(Files.size(path)).isGreaterThan(0);
        var image = ImageIO.read(path.toFile());
        assertThat(image).isNotNull();
        assertThat(image.getWidth()).isEqualTo(WIDTH);
        assertThat(image.getHeight()).isEqualTo(HEIGHT);
        assertThat(color(image, 110, 150)).isEqualTo(BASELINE);
        assertThat(color(image, 110, 435)).isEqualTo(BASELINE);
    }

    @Test
    void cacheOnlyModeUsesCacheColor() throws Exception {
        var image = render(suite(AotMode.TRUE, List.of(run(true, 100, List.of(sample(0, 10, true))))));
        assertThat(color(image, 110, 150)).isEqualTo(CACHE);
        assertThat(color(image, 110, 435)).isEqualTo(CACHE);
    }

    @Test
    void comparisonShowsBothModesAtTheirMeasuredValues() throws Exception {
        var suite = suite(AotMode.COMPARE, List.of(
                run(false, 100, List.of(sample(0, 10, true))),
                run(true, 50, List.of(sample(1, 5, true)))));
        var image = render(suite);

        assertThat(color(image, 110, 150)).isEqualTo(BASELINE);
        assertThat(color(image, 1140, 232)).isEqualTo(CACHE);
        assertThat(color(image, 110, 435)).isEqualTo(BASELINE);
        assertThat(color(image, 1140, 542)).isEqualTo(CACHE);
    }

    @Test
    void noCompletedRunsDoesNotPlotStartupOrRequests() throws Exception {
        var image = render(suite(AotMode.COMPARE, List.of()));
        assertThat(color(image, 110, 150)).isNotEqualTo(BASELINE).isNotEqualTo(CACHE);
        assertThat(color(image, 110, 650)).isNotEqualTo(BASELINE).isNotEqualTo(CACHE);
    }

    @Test
    void emptyRequestsDoNotPlotSyntheticZeroLatency() throws Exception {
        var image = render(suite(AotMode.FALSE, List.of(run(false, 100, List.of()))));
        assertThat(color(image, 110, 150)).isEqualTo(BASELINE);
        assertThat(color(image, 110, 650)).isNotEqualTo(BASELINE);
    }

    @Test
    void failedOrMisroutedRequestsAreCrossesNotSuccessfulDots() throws Exception {
        var image = render(suite(AotMode.FALSE, List.of(run(false, 100, List.of(
                sample(0, 10, false), sample(1, 5, true))))));
        assertThat(color(image, 110, 435)).isEqualTo(BASELINE);
        assertThat(color(image, 110, 431)).isNotEqualTo(BASELINE);
        assertThat(color(image, 1140, 542)).isEqualTo(BASELINE);
        assertThat(color(image, 1140, 538)).isEqualTo(BASELINE);
    }

    @Test
    void exporterPublishesChartPath() throws Exception {
        var artifacts = new BenchmarkDataExporter().export(suite(AotMode.FALSE, List.of()), tempDir);
        assertThat(artifacts.chartPng()).isEqualTo(tempDir.resolve("latency-graph.png")).exists();
        assertThat(ImageIO.read(artifacts.chartPng().toFile())).isNotNull();
    }

    private BufferedImage render(BenchmarkSuiteResult suite) throws Exception {
        var path = tempDir.resolve("chart.png");
        BenchmarkPngChart.write(suite, path);
        return ImageIO.read(path.toFile());
    }

    private static Color color(BufferedImage image, int x, int y) {
        return new Color(image.getRGB(x, y));
    }

    private static BenchmarkSuiteResult suite(AotMode mode, List<BenchmarkRunResult> runs) {
        return new BenchmarkSuiteResult(mode, Instant.EPOCH, 2, 1, 1, runs, null);
    }

    private static BenchmarkRunResult run(boolean cache, long ttfrMillis, List<RequestSample> samples) {
        return new BenchmarkRunResult(BenchmarkRunResult.defaultLabel(cache), cache, Instant.EPOCH,
                ttfrMillis * 1_000_000, ttfrMillis, 1, 1, null,
                LatencyStatsCalculator.calculateFromSamples(samples), List.of(), Map.of(), samples);
    }

    private static RequestSample sample(int index, long millis, boolean success) {
        var branch = ExecutionBranch.CATALOG_FAST_HOT_LIST;
        return new RequestSample(index, branch, success ? branch : null, branch.category(), "GET", "/",
                success ? 200 : 500, 200, millis * 1_000_000, millis, millis, 0);
    }
}
