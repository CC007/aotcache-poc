import org.springframework.boot.gradle.tasks.bundling.BootJar
import org.springframework.boot.gradle.tasks.run.BootRun

plugins {
    id("aotcache.java-conventions")
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

val dbEngine = providers.gradleProperty("dbEngine")
    .getOrElse("h2")
    .lowercase()
val aotCacheEnabled = providers.gradleProperty("aotCache")
    .getOrElse("false")
    .equals("true", ignoreCase = true)

val bootJarArtifact = configurations.create("bootJarArtifact") {
    isCanBeConsumed = true
    isCanBeResolved = false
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

    implementation(libs.spring.boot.starter.web)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.data.jpa)

    implementation(libs.hibernate.core)
    implementation(libs.hibernate.community.dialects)
    runtimeOnly(libs.h2)
    runtimeOnly(libs.sqlite.jdbc)

    implementation(libs.asm)
    implementation(libs.asm.commons)
    implementation(libs.asm.tree)
    implementation(libs.asm.analysis)
    implementation(libs.asm.util)
    implementation(libs.byte.buddy)
    testRuntimeOnly(libs.byte.buddy.agent)

    testImplementation(libs.spring.boot.starter.test)

    aotCacheConsumer(project(path = ":integration-tests", configuration = "aotCacheArtifact"))
}

val bootJarTask = tasks.named<BootJar>("bootJar") {
    archiveFileName.set("store-app.jar")
}

artifacts {
    add(bootJarArtifact.name, bootJarTask)
}

tasks.named<BootRun>("bootRun") {
    systemProperty("app.db.engine", dbEngine)
    systemProperty("spring.profiles.active", dbEngine)
    if (aotCacheEnabled) {
        // Project Leyden / CDS AOT caches require the exact classpath layout used during training.
        // Because :integration-tests:test trains the cache against the packaged store-app.jar,
        // launch that identical packaged bootJar via Spring Boot's JarLauncher when AOT mode is active.
        dependsOn(bootJarTask, ":integration-tests:test", aotCacheConsumer)
        classpath = files(bootJarTask)
        mainClass.set("org.springframework.boot.loader.launch.JarLauncher")
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            val aotFile = aotCacheConsumer.singleFile
            require(aotFile.isFile) {
                "Expected trained AOT cache at ${aotFile.absolutePath} for -PaotCache=true; run :integration-tests:test first."
            }
            listOf("-XX:AOTCache=${aotFile.absolutePath}")
        })
    }
}
