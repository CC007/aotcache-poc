plugins {
    id("aotcache.java-conventions")
}

val dbEngine = providers.gradleProperty("dbEngine")
    .getOrElse("h2")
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

val aotCacheArtifact = configurations.create("aotCacheArtifact") {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named("aot-cache"))
        attribute(Usage.USAGE_ATTRIBUTE, objects.named("aot-cache-file"))
    }
}

dependencies {
    testImplementation(project(":api-contract"))
    testImplementation(project(":process-launcher"))
    bootJarConsumer(project(path = ":store-app", configuration = "bootJarArtifact"))
}

val aotOutputDir = layout.buildDirectory.dir("aot")
val aotCacheFile = aotOutputDir.map { it.file("store-app-$dbEngine.aot") }

val targetJavaLauncher = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(configuredJavaVersion))
}

val testTask = tasks.named<Test>("test") {
    inputs.files(bootJarConsumer)
        .withPropertyName("storeAppBootJar")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("dbEngine", dbEngine)
    outputs.dir(aotOutputDir)

    doFirst {
        aotOutputDir.get().asFile.mkdirs()
    }

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Dstore.app.jar=${bootJarConsumer.singleFile.absolutePath}",
            "-Daot.output.dir=${aotOutputDir.get().asFile.absolutePath}",
            "-Daot.cache.file=${aotCacheFile.get().asFile.absolutePath}",
            "-Dapp.db.engine=$dbEngine",
            "-Dtarget.java.executable=${targetJavaLauncher.get().executablePath.asFile.absolutePath}"
        )
    })
}

artifacts {
    add(aotCacheArtifact.name, aotCacheFile) {
        builtBy(testTask)
    }
}
