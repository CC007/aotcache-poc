package com.example.aotcache.benchmark;

import com.example.aotcache.contract.ContractJson;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * Exports machine-readable benchmark telemetry ({@code metrics.csv} and {@code summary.json}).
 */
public final class BenchmarkReportWriter {

    public static final String METRICS_CSV_FILENAME = "metrics.csv";
    public static final String SUMMARY_JSON_FILENAME = "summary.json";

    private static final String CSV_HEADER =
            "runLabel,aotCacheEnabled,dbEngine,sequenceIndex,httpMethod,endpoint,branch,targetBranch,status,latencyMicros,latencyMs";

    private final ObjectMapper jsonMapper;

    public BenchmarkReportWriter() {
        this.jsonMapper = ContractJson.createObjectMapper()
                .enable(SerializationFeature.INDENT_OUTPUT);
    }

    /**
     * Writes {@code metrics.csv} with per-request latency rows across all executed runs.
     */
    public Path writeMetricsCsv(BenchmarkSuiteResult suiteResult, Path outputDir) {
        Objects.requireNonNull(suiteResult, "suiteResult must not be null");
        Objects.requireNonNull(outputDir, "outputDir must not be null");
        try {
            Files.createDirectories(outputDir);
            Path csvFile = outputDir.resolve(METRICS_CSV_FILENAME).toAbsolutePath().normalize();
            try (BufferedWriter writer = Files.newBufferedWriter(csvFile, StandardCharsets.UTF_8)) {
                writer.write(CSV_HEADER);
                writer.newLine();
                for (SingleRunResult run : suiteResult.runs()) {
                    for (RequestSample sample : run.samples()) {
                        writer.write(escapeCsv(run.runLabel()));
                        writer.write(',');
                        writer.write(Boolean.toString(run.aotCacheEnabled()));
                        writer.write(',');
                        writer.write(escapeCsv(run.dbEngine().propertyValue()));
                        writer.write(',');
                        writer.write(Integer.toString(sample.sequenceIndex()));
                        writer.write(',');
                        writer.write(escapeCsv(sample.httpMethod()));
                        writer.write(',');
                        writer.write(escapeCsv(sample.endpoint()));
                        writer.write(',');
                        writer.write(sample.observedBranch().name());
                        writer.write(',');
                        writer.write(sample.targetBranch().name());
                        writer.write(',');
                        writer.write(Integer.toString(sample.httpStatus()));
                        writer.write(',');
                        writer.write(String.format(Locale.ROOT, "%.3f", sample.latencyMicros()));
                        writer.write(',');
                        writer.write(String.format(Locale.ROOT, "%.4f", sample.latencyMillis()));
                        writer.newLine();
                    }
                }
            }
            return csvFile;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write benchmark CSV metrics to " + outputDir, e);
        }
    }

    /**
     * Writes {@code summary.json} containing cold-start TTFR, latency percentiles, per-branch counts,
     * JVM metadata/AOT flags, and speedup deltas (when in {@code compare} mode).
     */
    public Path writeSummaryJson(BenchmarkSuiteResult suiteResult, Path outputDir) {
        Objects.requireNonNull(suiteResult, "suiteResult must not be null");
        Objects.requireNonNull(outputDir, "outputDir must not be null");
        try {
            Files.createDirectories(outputDir);
            Path jsonFile = outputDir.resolve(SUMMARY_JSON_FILENAME).toAbsolutePath().normalize();
            SummaryDocument summaryDoc = SummaryDocument.fromSuiteResult(suiteResult);
            jsonMapper.writeValue(jsonFile.toFile(), summaryDoc);
            return jsonFile;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write benchmark summary JSON to " + outputDir, e);
        }
    }

    static String escapeCsv(String raw) {
        if (raw == null) {
            return "";
        }
        if (raw.indexOf(',') >= 0 || raw.indexOf('"') >= 0 || raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0) {
            return "\"" + raw.replace("\"", "\"\"") + "\"";
        }
        return raw;
    }

    /**
     * Concise, structured JSON summary view without repeating raw per-sample arrays.
     */
    public record SummaryDocument(
            String generatedAt,
            String aotMode,
            String dbEngine,
            int requestCount,
            long seed,
            String benchmarkJvmVersion,
            java.util.List<RunSummaryView> runs,
            ComparisonSummary comparison
    ) {
        static SummaryDocument fromSuiteResult(BenchmarkSuiteResult suite) {
            java.util.List<RunSummaryView> views = suite.runs().stream()
                    .map(r -> new RunSummaryView(
                            r.runId(),
                            r.runLabel(),
                            r.aotCacheEnabled(),
                            r.dbEngine().propertyValue(),
                            r.seed(),
                            r.javaVersion(),
                            r.jvmAotFlags(),
                            r.probeAttempts(),
                            r.ttfrNanos(),
                            r.ttfrMicros(),
                            r.ttfrMillis(),
                            r.stats()
                    ))
                    .toList();
            return new SummaryDocument(
                    suite.generatedAt().toString(),
                    suite.aotMode().cliValue(),
                    suite.dbEngine().propertyValue(),
                    suite.requestCount(),
                    suite.seed(),
                    suite.benchmarkJvmVersion(),
                    views,
                    suite.comparison()
            );
        }
    }

    public record RunSummaryView(
            String runId,
            String runLabel,
            boolean aotCacheEnabled,
            String dbEngine,
            long seed,
            String javaVersion,
            java.util.List<String> jvmAotFlags,
            int probeAttempts,
            long ttfrNanos,
            double ttfrMicros,
            double ttfrMillis,
            LatencyStats stats
    ) {
    }
}
