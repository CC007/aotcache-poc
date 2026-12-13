plugins {
    application
    id("aotcache.java-conventions")
}

val dbEngine = providers.gradleProperty("dbEngine")
    .getOrElse("h2")
    .lowercase()
val aotCacheMode = providers.gradleProperty("aotCache")
    .getOrElse("compare")
    .lowercase()
val configuredJavaVersion = providers.gradleProperty("javaVersion")
    .getOrElse("27")
    .toInt()

val bootJarConsumer = configurations.create("bootJarConsumer") {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(Usage.USAGE_ATTRIBUTE, objects.named("boot-jar"))
    }
}

val aotCacheConsumer = configurations.create("aotCacheConsumer") {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named("aot-cache"))
        attribute(Usage.USAGE_ATTRIBUTE, objects.named("aot-cache-file"))
    }
}

dependencies {
    implementation(project(":api-contract"))
    implementation(project(":process-launcher"))

    bootJarConsumer(project(path = ":store-app", configuration = "bootJarArtifact"))
    aotCacheConsumer(project(path = ":integration-tests", configuration = "aotCacheArtifact"))
}

application {
    mainClass.set("com.example.aotcache.benchmark.PerfBenchmarkMain")
}

val targetJavaLauncher = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(configuredJavaVersion))
}

val perfReportDir = layout.buildDirectory.dir("reports/perf")

tasks.register<JavaExec>("perfTest") {
    group = "verification"
    description = "Runs cold-start TTFR and post-startup latency benchmarks with HTML/SVG and PNG reports."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set(application.mainClass)
    javaLauncher.set(targetJavaLauncher)

    dependsOn(bootJarConsumer)
    if (aotCacheMode != "false") {
        dependsOn(aotCacheConsumer)
    }

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        val args = mutableListOf(
            "-Djava.awt.headless=true",
            "-Dstore.app.jar=${bootJarConsumer.singleFile.absolutePath}",
            "-Dapp.db.engine=$dbEngine",
            "-Daot.cache.mode=$aotCacheMode",
            "-Dperf.report.dir=${perfReportDir.get().asFile.absolutePath}",
            "-Dtarget.java.executable=${targetJavaLauncher.get().executablePath.asFile.absolutePath}"
        )
        if (aotCacheMode != "false") {
            args.add("-Daot.cache.file=${aotCacheConsumer.singleFile.absolutePath}")
        }
        args
    })
}
