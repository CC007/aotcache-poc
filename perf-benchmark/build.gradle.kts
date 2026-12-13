plugins {
    application
    id("aotcache.java-conventions")
}

val bootJarConsumer = configurations.create("bootJarConsumer") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val aotCacheConsumer = configurations.create("aotCacheConsumer") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    implementation(project(":api-contract"))
    implementation(project(":process-launcher"))

    bootJarConsumer(project(path = ":store-app", configuration = "bootJarArtifact"))
    aotCacheConsumer(project(path = ":integration-tests", configuration = "aotCacheArtifact"))
}

application {
    mainClass = "com.example.aotcache.benchmark.PerfBenchmarkMain"
}

val aotCacheMode = providers.gradleProperty("aotCache")
    .map { it.lowercase() }
    .getOrElse("compare")

val perfReportDir = layout.buildDirectory.dir("reports/perf")
val java27Launcher = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(27)
}

tasks.register<JavaExec>("perfTest") {
    group = "verification"
    description = "Runs cold-start TTFR and post-startup latency benchmarks."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = application.mainClass
    javaLauncher = java27Launcher

    dependsOn(bootJarConsumer)
    if (aotCacheMode != "false") {
        dependsOn(aotCacheConsumer)
    }

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        buildList {
            add("-Djava.awt.headless=true")
            add("-Dstore.app.jar=${bootJarConsumer.singleFile.absolutePath}")
            add("-Daot.cache.mode=$aotCacheMode")
            add("-Dperf.report.dir=${perfReportDir.get().asFile.absolutePath}")
            add("-Dtarget.java.executable=${java27Launcher.get().executablePath.asFile.absolutePath}")
            if (aotCacheMode != "false") {
                add("-Daot.cache.file=${aotCacheConsumer.singleFile.absolutePath}")
            }
        }
    })
}
