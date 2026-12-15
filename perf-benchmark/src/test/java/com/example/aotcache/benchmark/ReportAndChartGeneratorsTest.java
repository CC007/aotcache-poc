package com.example.aotcache.benchmark;

import com.example.aotcache.contract.DatabaseEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ReportAndChartGeneratorsTest {

    @TempDir
    Path tempDir;

    @Test
    void rendersSelfContainedHtmlSvgReportForSingleAndCompareModes() throws Exception {
        HtmlSvgReportGenerator generator = new HtmlSvgReportGenerator();

        // 1. Compare mode (AOTCache OFF vs AOTCache ON)
        BenchmarkSuiteResult compareSuite =
                LatencyStatsAndReportWriterTest.SampleFixtures.buildCompareSuite(DatabaseEngine.H2, 60);
        Path compareHtmlPath = generator.generate(compareSuite, tempDir.resolve("compare"));
        assertThat(compareHtmlPath).exists().isRegularFile();

        String compareHtml = Files.readString(compareHtmlPath);
        assertThat(compareHtml)
                .startsWith("<!DOCTYPE html>")
                .contains("<svg")
                .contains("id=\"ttfr-svg-chart\"")
                .contains("id=\"post-startup-latency-svg\"")
                .contains("<path class=\"raw-series\"")
                .contains("<path class=\"moving-average-series\"")
                .contains("AOTCache OFF")
                .contains("AOTCache ON")
                .contains("920.00 ms")
                .contains("370.00 ms")
                .contains("AOTCache Cold-Start Speedup")
                .doesNotContain("https://cdn")
                .doesNotContain("http://");

        // 2. Single-run mode (AOTCache ON only)
        BenchmarkSuiteResult singleSuite =
                LatencyStatsAndReportWriterTest.SampleFixtures.buildSingleSuite(true, DatabaseEngine.SQLITE, 40);
        Path singleHtmlPath = generator.generate(singleSuite, tempDir.resolve("single-on"));
        String singleHtml = Files.readString(singleHtmlPath);
        assertThat(singleHtml)
                .contains("<svg")
                .contains("AOTCache ON")
                .contains("SQLITE")
                .contains("390.00 ms")
                .doesNotContain("AOTCache OFF")
                .doesNotContain("AOTCache Cold-Start Speedup");
    }

    @Test
    void rendersNonBlankHeadlessPngChartsForSingleAndCompareModes() throws Exception {
        PngLatencyChartGenerator generator = new PngLatencyChartGenerator(1280, 780);

        // 1. Compare overlay PNG
        BenchmarkSuiteResult compareSuite =
                LatencyStatsAndReportWriterTest.SampleFixtures.buildCompareSuite(DatabaseEngine.H2, 80);
        Path comparePng = generator.generate(compareSuite, tempDir.resolve("png-compare"));

        assertThat(comparePng).exists().isRegularFile();
        assertThat(Files.size(comparePng)).isGreaterThan(5_000L);

        BufferedImage readCompare = ImageIO.read(comparePng.toFile());
        assertThat(readCompare).isNotNull();
        assertThat(readCompare.getWidth()).isEqualTo(1280);
        assertThat(readCompare.getHeight()).isEqualTo(780);
        assertDistinctColorsPresent(readCompare, 12);

        // 2. Single-run (false) PNG
        BenchmarkSuiteResult singleFalseSuite =
                LatencyStatsAndReportWriterTest.SampleFixtures.buildSingleSuite(false, DatabaseEngine.SQLITE, 45);
        Path singlePng = generator.generate(singleFalseSuite, tempDir.resolve("png-single"));

        assertThat(singlePng).exists().isRegularFile();
        assertThat(Files.size(singlePng)).isGreaterThan(5_000L);

        BufferedImage readSingle = ImageIO.read(singlePng.toFile());
        assertThat(readSingle).isNotNull();
        assertThat(readSingle.getWidth()).isEqualTo(1280);
        assertThat(readSingle.getHeight()).isEqualTo(780);
        assertDistinctColorsPresent(readSingle, 8);
    }

    private static void assertDistinctColorsPresent(BufferedImage image, int minDistinctColors) {
        Set<Integer> sampledColors = new HashSet<>();
        for (int y = 0; y < image.getHeight(); y += 4) {
            for (int x = 0; x < image.getWidth(); x += 4) {
                sampledColors.add(image.getRGB(x, y));
            }
        }
        assertThat(sampledColors.size())
                .as("Rendered PNG should contain rich chart foreground, curves, bars, and text pixels")
                .isGreaterThanOrEqualTo(minDistinctColors);
    }
}
