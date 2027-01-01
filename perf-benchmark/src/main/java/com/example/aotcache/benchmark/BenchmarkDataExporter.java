package com.example.aotcache.benchmark;

import com.example.aotcache.contract.ContractJson;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static java.util.Objects.requireNonNull;

/**
 * Exports benchmark raw latency series ({@code metrics.csv}) and Jackson-serialized aggregate statistics
 * ({@code summary.json}) into the configured {@code perf.report.dir}.
 */
public final class BenchmarkDataExporter {

    public static final String METRICS_CSV_FILENAME = "metrics.csv";
    public static final String SUMMARY_JSON_FILENAME = "summary.json";

    public static final String CSV_HEADER = String.join(",",
            "run_label",
            "aot_cache_enabled",
            "ttfr_nanos",
            "ttfr_millis",
            "sequence_index",
            "expected_branch",
            "observed_branch",
            "category",
            "http_method",
            "request_path",
            "http_status",
            "expected_http_status",
            "latency_nanos",
            "latency_millis",
            "moving_avg_millis",
            "elapsed_since_start_millis"
    );

    private final ObjectWriter jsonWriter;

    public BenchmarkDataExporter() {
        this(ContractJson.mapper());
    }

    public BenchmarkDataExporter(ObjectMapper objectMapper) {
        requireNonNull(objectMapper, "objectMapper");
        this.jsonWriter = objectMapper.writerWithDefaultPrettyPrinter();
    }

    /**
     * Paths of exported benchmark artifacts.
     */
    public record ExportedArtifacts(
            Path metricsCsv,
            Path summaryJson,
            Path chartPng
    ) {
    }

    public ExportedArtifacts export(BenchmarkSuiteResult suiteResult, Path reportDir) throws IOException {
        requireNonNull(suiteResult, "suiteResult");
        requireNonNull(reportDir, "reportDir");

        Files.createDirectories(reportDir);
        Path csvPath = reportDir.resolve(METRICS_CSV_FILENAME);
        Path jsonPath = reportDir.resolve(SUMMARY_JSON_FILENAME);
        var chartPath = reportDir.resolve(BenchmarkPngChart.FILENAME);

        writeMetricsCsv(suiteResult, csvPath);
        writeSummaryJson(suiteResult, jsonPath);
        BenchmarkPngChart.write(suiteResult, chartPath);

        return new ExportedArtifacts(csvPath, jsonPath, chartPath);
    }

    public void writeMetricsCsv(BenchmarkSuiteResult suiteResult, Path csvFile) throws IOException {
        requireNonNull(suiteResult, "suiteResult");
        requireNonNull(csvFile, "csvFile");
        if (csvFile.getParent() != null) {
            Files.createDirectories(csvFile.getParent());
        }

        try (BufferedWriter writer = Files.newBufferedWriter(csvFile, StandardCharsets.UTF_8)) {
            writer.write(CSV_HEADER);
            writer.write('\n');

            for (BenchmarkRunResult run : suiteResult.runs()) {
                for (RequestSample sample : run.samples()) {
                    String observedBranch = sample.observedBranch() != null ? sample.observedBranch().name() : "";
                    String row = String.join(",",
                            escapeCsv(run.runLabel()),
                            Boolean.toString(run.aotCacheEnabled()),
                            Long.toString(run.ttfrNanos()),
                            formatDecimal(run.ttfrMillis()),
                            Integer.toString(sample.sequenceIndex()),
                            escapeCsv(sample.expectedBranch().name()),
                            escapeCsv(observedBranch),
                            escapeCsv(sample.category().name()),
                            escapeCsv(sample.httpMethod()),
                            escapeCsv(sample.requestPath()),
                            Integer.toString(sample.httpStatus()),
                            Integer.toString(sample.expectedHttpStatus()),
                            Long.toString(sample.latencyNanos()),
                            formatDecimal(sample.latencyMillis()),
                            formatDecimal(sample.movingAverageMillis()),
                            formatDecimal(sample.elapsedSinceStartMillis())
                    );
                    writer.write(row);
                    writer.write('\n');
                }
            }
        }
    }

    public void writeSummaryJson(BenchmarkSuiteResult suiteResult, Path jsonFile) throws IOException {
        requireNonNull(suiteResult, "suiteResult");
        requireNonNull(jsonFile, "jsonFile");
        if (jsonFile.getParent() != null) {
            Files.createDirectories(jsonFile.getParent());
        }
        byte[] payload = jsonWriter.writeValueAsBytes(suiteResult);
        Files.write(jsonFile, payload);
    }

    static String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuoting = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        if (!needsQuoting) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static String formatDecimal(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }
}
