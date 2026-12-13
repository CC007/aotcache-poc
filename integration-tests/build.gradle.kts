plugins {
    id("aotcache.java-conventions")
}

val bootJar = configurations.create("bootJar") {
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
    bootJar(project(path = ":store-app", configuration = "bootJarArtifact"))
}

val aotCacheFile = layout.buildDirectory.file("aot/store-app.aot")

val testTask = tasks.named<Test>("test") {
    inputs.files(bootJar).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(aotCacheFile)

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Dstore.app.jar=${bootJar.singleFile.absolutePath}",
            "-Daot.cache.file=${aotCacheFile.get().asFile.absolutePath}"
        )
    })
}

artifacts {
    add(aotCacheArtifact.name, aotCacheFile) {
        builtBy(testTask)
    }
}
