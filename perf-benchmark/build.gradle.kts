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
    implementation(platform(libs.jackson.bom))
    testImplementation(platform(libs.jackson.bom))

    implementation(project(":store-client"))

    bootJar(project(path = ":store-app", configuration = "bootJarArtifact"))
    aotCache(project(path = ":integration-tests", configuration = "aotCacheArtifact"))
}

application {
    mainClass = "com.example.aotcache.benchmark.PerfBenchmarkMain"
}

val aotCacheMode = providers.gradleProperty("aotCache")
    .map { it.lowercase() }
    .getOrElse("compare")

val perfReportDir = layout.buildDirectory.dir("reports/perf")

tasks.register<JavaExec>("perfTest") {
    group = "verification"
    description = "Runs cold-start TTFR and post-startup latency benchmarks."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    javaLauncher = javaToolchains.launcherFor(java.toolchain)

    dependsOn(bootJar)
    if (aotCacheMode != "false") {
        dependsOn(aotCache)
    }

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        buildList {
            add("-Djava.awt.headless=true")
            add("-Dstore.app.jar=${bootJar.singleFile.absolutePath}")
            add("-Daot.cache.mode=$aotCacheMode")
            add("-Dperf.report.dir=${perfReportDir.get().asFile.absolutePath}")
            if (aotCacheMode != "false") {
                add("-Daot.cache.file=${aotCache.singleFile.absolutePath}")
            }
        }
    })
}
