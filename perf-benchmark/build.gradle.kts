plugins {
    application
    id("aotcache.java-conventions")
}

val bootJar = configurations.create("bootJar") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val aotCache = configurations.create("aotCache") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    implementation(project(":api-contract"))
    implementation(project(":process-launcher"))

    bootJar(project(path = ":store-app", configuration = "bootJarArtifact"))
    aotCache(project(path = ":integration-tests", configuration = "aotCacheArtifact"))
}

application {
    mainClass = "com.example.aotcache.benchmark.PerfBenchmarkMain"
}

val java27Launcher = javaToolchains.launcherFor(java.toolchain)

val aotCacheMode = providers.gradleProperty("aotCache")
    .map { it.trim().lowercase() }
    .getOrElse("compare")

val dbEngineProp = providers.gradleProperty("dbEngine")
    .map { it.trim().lowercase() }
    .getOrElse("h2")

val perfRequestsProp = providers.gradleProperty("perfRequests").orNull
val perfSeedProp = providers.gradleProperty("perfSeed").orNull

val perfReportDir = layout.buildDirectory.dir("reports/perf")

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Djava.awt.headless=true",
            "-Djava.executable=${java27Launcher.get().executablePath.asFile.absolutePath}"
        )
    })
}

tasks.register<JavaExec>("perfTest") {
    group = "verification"
    description = "Runs cold-start TTFR and post-startup latency benchmarks."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    javaLauncher = java27Launcher

    dependsOn(bootJar)
    if (aotCacheMode != "false") {
        dependsOn(aotCache)
    }

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        buildList {
            add("-Djava.awt.headless=true")
            add("-Djava.executable=${java27Launcher.get().executablePath.asFile.absolutePath}")
            add("-Dstore.app.jar=${bootJar.singleFile.absolutePath}")
            add("-Daot.cache.mode=$aotCacheMode")
            add("-Ddb.engine=$dbEngineProp")
            add("-Dperf.report.dir=${perfReportDir.get().asFile.absolutePath}")
            if (!perfRequestsProp.isNullOrBlank()) {
                add("-Dperf.requests=$perfRequestsProp")
            }
            if (!perfSeedProp.isNullOrBlank()) {
                add("-Dperf.seed=$perfSeedProp")
            }
            if (aotCacheMode != "false") {
                add("-Daot.cache.file=${aotCache.singleFile.absolutePath}")
            }
        }
    })
}
