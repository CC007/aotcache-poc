plugins {
    id("aotcache.java-conventions")
}

val bootJarConsumer = configurations.create("bootJarConsumer") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val aotCacheArtifact = configurations.create("aotCacheArtifact") {
    isCanBeConsumed = true
    isCanBeResolved = false
}

dependencies {
    testImplementation(project(":api-contract"))
    testImplementation(project(":process-launcher"))
    bootJarConsumer(project(path = ":store-app", configuration = "bootJarArtifact"))
}

val aotOutputDir = layout.buildDirectory.dir("aot")
val aotCacheFile = aotOutputDir.map { it.file("store-app.aot") }
val java27Launcher = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(27)
}

val testTask = tasks.named<Test>("test") {
    inputs.files(bootJarConsumer).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(aotOutputDir)

    doFirst {
        aotOutputDir.get().asFile.mkdirs()
    }

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Dstore.app.jar=${bootJarConsumer.singleFile.absolutePath}",
            "-Daot.output.dir=${aotOutputDir.get().asFile.absolutePath}",
            "-Daot.cache.file=${aotCacheFile.get().asFile.absolutePath}",
            "-Dtarget.java.executable=${java27Launcher.get().executablePath.asFile.absolutePath}"
        )
    })
}

artifacts {
    add(aotCacheArtifact.name, aotCacheFile) {
        builtBy(testTask)
    }
}
