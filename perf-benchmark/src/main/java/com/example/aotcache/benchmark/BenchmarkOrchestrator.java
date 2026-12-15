package com.example.aotcache.benchmark;

import com.example.aotcache.launcher.AotMode;
import com.example.aotcache.launcher.DatabaseDirectoryManager;
import com.example.aotcache.launcher.HealthMetadataResponse;
import com.example.aotcache.launcher.LaunchConfig;
import com.example.aotcache.launcher.RunningJvmProcess;
import com.example.aotcache.launcher.StandaloneJvmRunner;
import com.example.aotcache.launcher.TtfrMeasurement;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Coordinates cold-start JVM executions ({@code AOTCache OFF}, {@code AOTCache ON}, or back-to-back
 * {@code compare}), deterministic post-startup HTTP workload execution, percentile aggregation,
 * and dual report/chart generation ({@code metrics.csv}, {@code summary.json},
 * {@code latency-report.html}, and {@code latency-graph.png}).
 */
public final class BenchmarkOrchestrator {

    public static final String LABEL_AOT_OFF = "AOTCache OFF";
    public static final String LABEL_AOT_ON = "AOTCache ON";

    private final StandaloneJvmRunner jvmRunner;
    private final WorkloadClient workloadClient;
    private final BenchmarkReportWriter reportWriter;
    private final HtmlSvgReportGenerator htmlReportGenerator;
    private final PngLatencyChartGenerator pngChartGenerator;

    public BenchmarkOrchestrator() {
        this(
                new StandaloneJvmRunner(),
                new WorkloadClient(),
                new BenchmarkReportWriter(),
                new HtmlSvgReportGenerator(),
                new PngLatencyChartGenerator()
        );
    }

    public BenchmarkOrchestrator(
            StandaloneJvmRunner jvmRunner,
            WorkloadClient workloadClient,
            BenchmarkReportWriter reportWriter,
            HtmlSvgReportGenerator htmlReportGenerator,
            PngLatencyChartGenerator pngChartGenerator
    ) {
        this.jvmRunner = Objects.requireNonNull(jvmRunner, "jvmRunner must not be null");
        this.workloadClient = Objects.requireNonNull(workloadClient, "workloadClient must not be null");
        this.reportWriter = Objects.requireNonNull(reportWriter, "reportWriter must not be null");
        this.htmlReportGenerator = Objects.requireNonNull(htmlReportGenerator, "htmlReportGenerator must not be null");
        this.pngChartGenerator = Objects.requireNonNull(pngChartGenerator, "pngChartGenerator must not be null");
    }

    /**
     * Executes the full benchmark suite according to {@code config} and writes all CSV, JSON,
     * HTML/SVG, and headless PNG artifacts into {@link BenchmarkConfig#outputDir()}.
     */
    public OrchestrationOutcome runAndExport(BenchmarkConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        BenchmarkSuiteResult suiteResult = executeSuite(config);
        BenchmarkSuiteResult.GeneratedArtifacts artifacts = exportArtifacts(suiteResult, config.outputDir());
        return new OrchestrationOutcome(suiteResult, artifacts);
    }

    /**
     * Runs the configured cold-start JVM run(s) and returns the aggregated {@link BenchmarkSuiteResult}.
     */
    public BenchmarkSuiteResult executeSuite(BenchmarkConfig config) {
        Objects.requireNonNull(config, "config must not be null");

        List<AotMode> modes = config.aotMode().runSequence();
        List<SingleRunResult> runResults = new ArrayList<>(modes.size());

        for (AotMode mode : modes) {
            SingleRunResult result = executeSingleColdStartRun(config, mode);
            runResults.add(result);
        }

        ComparisonSummary comparison = null;
        if (config.aotMode().isComparison() && runResults.size() >= 2) {
            SingleRunResult offRun = runResults.stream()
                    .filter(r -> !r.aotCacheEnabled())
                    .findFirst()
                    .orElse(runResults.get(0));
            SingleRunResult onRun = runResults.stream()
                    .filter(SingleRunResult::aotCacheEnabled)
                    .findFirst()
                    .orElse(runResults.get(1));
            comparison = ComparisonSummary.compute(offRun.stats(), onRun.stats());
        }

        return new BenchmarkSuiteResult(
                Instant.now(),
                config.aotMode(),
                config.dbEngine(),
                config.requestCount(),
                config.seed(),
                Runtime.version().toString(),
                runResults,
                comparison
        );
    }

    /**
     * Exports {@code metrics.csv}, {@code summary.json}, {@code latency-report.html}, and
     * {@code latency-graph.png} for a completed {@link BenchmarkSuiteResult}.
     */
    public BenchmarkSuiteResult.GeneratedArtifacts exportArtifacts(BenchmarkSuiteResult suiteResult, Path outputDir) {
        Objects.requireNonNull(suiteResult, "suiteResult must not be null");
        Objects.requireNonNull(outputDir, "outputDir must not be null");

        Path normalizedOut = outputDir.toAbsolutePath().normalize();
        Path csvPath = reportWriter.writeMetricsCsv(suiteResult, normalizedOut);
        Path jsonPath = reportWriter.writeSummaryJson(suiteResult, normalizedOut);
        Path htmlPath = htmlReportGenerator.generate(suiteResult, normalizedOut);
        Path pngPath = pngChartGenerator.generate(suiteResult, normalizedOut);

        return new BenchmarkSuiteResult.GeneratedArtifacts(normalizedOut, csvPath, jsonPath, htmlPath, pngPath);
    }

    private SingleRunResult executeSingleColdStartRun(BenchmarkConfig config, AotMode aotMode) {
        boolean cacheEnabled = (aotMode == AotMode.USE_CACHE);
        String runId = cacheEnabled ? "aot-on" : "aot-off";
        String runLabel = cacheEnabled ? LABEL_AOT_ON : LABEL_AOT_OFF;

        com.example.aotcache.launcher.DatabaseEngine launcherEngine =
                com.example.aotcache.launcher.DatabaseEngine.fromEnum(config.dbEngine());

        Path dbBaseDir = config.workDir().resolve("db-" + runId);
        Path isolatedDbDir = DatabaseDirectoryManager.allocateIsolatedDirectory(dbBaseDir, launcherEngine);
        Path logDir = config.workDir().resolve("logs-" + runId);

        LaunchConfig.Builder launchBuilder = LaunchConfig.builder()
                .javaExecutable(config.javaExecutable())
                .jarPath(config.jarPath())
                .port(0)
                .dbEngine(launcherEngine)
                .dbDirectory(isolatedDbDir)
                .cleanDbDirectoryOnLaunch(true)
                .aotMode(aotMode)
                .readinessTimeout(config.readinessTimeout())
                .pollInterval(config.pollInterval())
                .logDirectory(logDir)
                .extraJvmArgs(config.extraJvmArgs())
                .extraAppArgs(config.extraAppArgs());

        if (cacheEnabled) {
            launchBuilder.aotCacheFile(config.aotCacheFile());
        }

        LaunchConfig launchConfig = launchBuilder.build();

        TtfrMeasurement ttfr;
        HealthMetadataResponse health;
        List<String> resolvedAotFlags;
        WorkloadClient.WorkloadRunTelemetry telemetry;

        try (RunningJvmProcess running = jvmRunner.start(launchConfig)) {
            ttfr = running.ttfr();
            health = running.healthMetadata();
            resolvedAotFlags = extractAotFlags(health, running.commandPlan().primaryCommand());

            telemetry = workloadClient.executeWorkload(
                    running.baseUri(),
                    runLabel,
                    config.requestCount(),
                    config.seed()
            );
        }

        LatencyStats stats = LatencyStatsCalculator.calculate(
                ttfr.ttfrNanos(),
                telemetry.workloadElapsedNanos(),
                telemetry.samples()
        );

        String serverJavaVersion = extractServerJavaVersion(ttfr.rawResponseBody());

        return new SingleRunResult(
                runId,
                runLabel,
                cacheEnabled,
                config.dbEngine(),
                config.seed(),
                serverJavaVersion,
                resolvedAotFlags,
                ttfr.probeAttempts(),
                ttfr.ttfrNanos(),
                ttfr.ttfrMicros(),
                ttfr.ttfrMillis(),
                telemetry.workloadElapsedNanos(),
                stats,
                telemetry.samples()
        );
    }

    private static List<String> extractAotFlags(HealthMetadataResponse health, List<String> primaryCommand) {
        if (health != null && !health.jvmAotFlags().isEmpty()) {
            return health.jvmAotFlags();
        }
        return primaryCommand.stream()
                .filter(arg -> arg.startsWith("-XX:AOT") || arg.startsWith("-XX:+AOT") || arg.startsWith("-XX:-AOT"))
                .toList();
    }

    private static String extractServerJavaVersion(String rawHealthBody) {
        if (rawHealthBody != null && rawHealthBody.trim().startsWith("{")) {
            try {
                com.example.aotcache.contract.HealthMetadataResponse fullHealth =
                        HealthMetadataResponse.parseBodyAs(
                                rawHealthBody,
                                com.example.aotcache.contract.HealthMetadataResponse.class
                        );
                if (fullHealth.javaVersion() != null && !fullHealth.javaVersion().isBlank()) {
                    return fullHealth.javaVersion();
                }
            } catch (RuntimeException ignored) {
                // Fallback to current runtime version if health endpoint uses compact format
            }
        }
        return Runtime.version().toString();
    }

    /**
     * Formats a concise human-readable console summary of the benchmark run.
     */
    public static String formatConsoleSummary(OrchestrationOutcome outcome) {
        BenchmarkSuiteResult suite = outcome.suiteResult();
        BenchmarkSuiteResult.GeneratedArtifacts files = outcome.artifacts();
        StringBuilder sb = new StringBuilder(512);
        sb.append(System.lineSeparator());
        sb.append("=== Project Leyden AOTCache Benchmark Summary (DB=")
                .append(suite.dbEngine().propertyValue().toUpperCase(Locale.ROOT))
                .append(", mode=").append(suite.aotMode().cliValue())
                .append(", requests=").append(suite.requestCount())
                .append(") ===").append(System.lineSeparator());

        for (SingleRunResult run : suite.runs()) {
            LatencyStats s = run.stats();
            sb.append(String.format(
                    Locale.ROOT,
                    "  %-13s | TTFR: %7.2f ms | p50: %6.2f ms | p90: %6.2f ms | p95: %6.2f ms | p99: %6.2f ms | %7.1f req/s%n",
                    run.runLabel(),
                    run.ttfrMillis(),
                    s.p50Millis(),
                    s.p90Millis(),
                    s.p95Millis(),
                    s.p99Millis(),
                    s.throughputRequestsPerSec()
            ));
        }
        if (suite.isComparison()) {
            ComparisonSummary cmp = suite.comparison();
            sb.append(String.format(
                    Locale.ROOT,
                    "  Speedup       | TTFR: %.2fx (%+.1f%% / %+.2f ms) | p50: %+.1f%% | p95: %+.1f%% | throughput: %+.1f%%%n",
                    cmp.ttfrSpeedupFactor(),
                    -cmp.ttfrReductionPercent(),
                    -cmp.ttfrDeltaMillis(),
                    -cmp.p50ReductionPercent(),
                    -cmp.p95ReductionPercent(),
                    cmp.throughputGainPercent()
            ));
        }
        sb.append("  Artifacts:").append(System.lineSeparator());
        sb.append("    - HTML/SVG Report : ").append(files.htmlReport()).append(System.lineSeparator());
        sb.append("    - PNG Chart       : ").append(files.pngChart()).append(System.lineSeparator());
        sb.append("    - Summary JSON    : ").append(files.summaryJson()).append(System.lineSeparator());
        sb.append("    - Metrics CSV     : ").append(files.metricsCsv()).append(System.lineSeparator());
        return sb.toString();
    }

    public record OrchestrationOutcome(
            BenchmarkSuiteResult suiteResult,
            BenchmarkSuiteResult.GeneratedArtifacts artifacts
    ) {
    }
}
