package com.example.aotcache.benchmark;

/**
 * CLI and Gradle {@code perfTest} entrypoint for cold-start TTFR and post-startup latency benchmarking.
 */
public final class PerfBenchmarkMain {

    private PerfBenchmarkMain() {
    }

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "true");
        BenchmarkConfig config = BenchmarkConfig.fromArgsAndSystemProperties(args);
        WorkloadClient workloadClient = new WorkloadClient(config.requestTimeout());
        BenchmarkOrchestrator orchestrator = new BenchmarkOrchestrator(
                new com.example.aotcache.launcher.StandaloneJvmRunner(),
                workloadClient,
                new BenchmarkReportWriter(),
                new HtmlSvgReportGenerator(),
                new PngLatencyChartGenerator()
        );
        BenchmarkOrchestrator.OrchestrationOutcome outcome = orchestrator.runAndExport(config);
        System.out.println(BenchmarkOrchestrator.formatConsoleSummary(outcome));
    }
}
