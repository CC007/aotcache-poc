plugins {
    id("aotcache.java-conventions")
}

val bootJar = configurations.create("bootJar") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val dbSetupBootJar = configurations.create("dbSetupBootJar") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val aotCacheArtifact = configurations.create("aotCacheArtifact") {
    isCanBeConsumed = true
    isCanBeResolved = false
}

dependencies {
    testImplementation(platform(libs.jackson.bom))
    testImplementation(project(":store-client"))
    bootJar(project(path = ":store-app", configuration = "bootJarArtifact"))
    dbSetupBootJar(project(path = ":store-db-setup", configuration = "dbSetupBootJarArtifact"))
}

val aotCacheFile = layout.buildDirectory.file("aot/store-app.aot")

val testTask = tasks.named<Test>("test") {
    inputs.files(bootJar, dbSetupBootJar).withPathSensitivity(PathSensitivity.RELATIVE)
    val launcher = javaToolchains.launcherFor(java.toolchain)

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Dstore.app.jar=${bootJar.singleFile.absolutePath}",
            "-Dstore.db.setup.jar=${dbSetupBootJar.singleFile.absolutePath}",
            "-Djava.executable=${launcher.get().executablePath.asFile.absolutePath}"
        )
    })
}

artifacts {
    add(aotCacheArtifact.name, aotCacheFile) {
        builtBy(testTask)
    }
}
