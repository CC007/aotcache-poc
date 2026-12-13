import org.springframework.boot.gradle.tasks.bundling.BootJar
import org.springframework.boot.gradle.tasks.run.BootRun

plugins {
    id("aotcache.java-conventions")
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

val bootJarArtifact = configurations.create("bootJarArtifact") {
    isCanBeConsumed = true
    isCanBeResolved = false
}

val aotCacheConsumer = configurations.create("aotCacheConsumer") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    implementation(project(":api-contract"))

    implementation(libs.spring.boot.starter.web)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.data.jpa)

    implementation(libs.hibernate.community.dialects)
    runtimeOnly(libs.h2)
    runtimeOnly(libs.sqlite.jdbc)

    testRuntimeOnly(libs.byte.buddy.agent)
    testImplementation(libs.spring.boot.starter.test)

    aotCacheConsumer(project(path = ":integration-tests", configuration = "aotCacheArtifact"))
}

val bootJarTask = tasks.named<BootJar>("bootJar") {
    archiveFileName = "store-app.jar"
}

artifacts {
    add(bootJarArtifact.name, bootJarTask)
}

val aotCacheEnabled = providers.gradleProperty("aotCache")
    .map { it.equals("true", ignoreCase = true) }
    .getOrElse(false)

tasks.named<BootRun>("bootRun") {
    if (aotCacheEnabled) {
        // Launch the packaged bootJar so the runtime classpath matches the layout trained in :integration-tests:test.
        dependsOn(bootJarTask, aotCacheConsumer)
        classpath = files(bootJarTask)
        mainClass = "org.springframework.boot.loader.launch.JarLauncher"
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            listOf("-XX:AOTCache=${aotCacheConsumer.singleFile.absolutePath}")
        })
    }
}
