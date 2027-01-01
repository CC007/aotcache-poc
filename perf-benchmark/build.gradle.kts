plugins {
    application
    id("aotcache.java-conventions")
}

val bootJar = configurations.create("bootJar") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val dbSetupJar = configurations.create("dbSetupJar") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val aotCache = configurations.create("aotCache") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    implementation(project(":store-client"))
    testRuntimeOnly(libs.h2)

    bootJar(project(path = ":store-app", configuration = "bootJarArtifact"))
    dbSetupJar(project(path = ":store-db-setup", configuration = "dbSetupBootJarArtifact"))
    aotCache(project(path = ":integration-tests", configuration = "aotCacheArtifact"))
}

application {
    mainClass = "com.example.aotcache.benchmark.PerfBenchmarkMain"
}

val aotCacheMode = providers.gradleProperty("aotCache")
    .map { it.lowercase() }
    .getOrElse("compare")

tasks.named<Test>("test") {
    inputs.files(dbSetupJar).withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dstore.db.setup.jar=${dbSetupJar.singleFile.absolutePath}")
    })
}

val perfReportDir = layout.buildDirectory.dir("reports/perf")

tasks.register<JavaExec>("perfTest") {
    group = "verification"
    description = "Runs cold-start TTFR and post-startup latency benchmarks."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    javaLauncher = javaToolchains.launcherFor(java.toolchain)

    dependsOn(bootJar, dbSetupJar)
    if (aotCacheMode != "false") {
        dependsOn(aotCache)
    }

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        buildList {
            add("-Djava.awt.headless=true")
            add("-Dstore.app.jar=${bootJar.singleFile.absolutePath}")
            add("-Dstore.db.setup.jar=${dbSetupJar.singleFile.absolutePath}")
            add("-Daot.cache.mode=$aotCacheMode")
            add("-Dperf.report.dir=${perfReportDir.get().asFile.absolutePath}")
            if (aotCacheMode != "false") {
                add("-Daot.cache.file=${aotCache.singleFile.absolutePath}")
            }
        }
    })
}
