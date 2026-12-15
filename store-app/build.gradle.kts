import org.springframework.boot.gradle.tasks.bundling.BootJar
import org.springframework.boot.gradle.tasks.run.BootRun

plugins {
    id("aotcache.java-conventions")
    alias(libs.plugins.spring.boot)
}

val bootJarArtifact = configurations.create("bootJarArtifact") {
    isCanBeConsumed = true
    isCanBeResolved = false
}

val aotCache = configurations.create("aotCache") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    implementation(platform(libs.spring.boot.dependencies))
    testImplementation(platform(libs.spring.boot.dependencies))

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

    aotCache(project(path = ":integration-tests", configuration = "aotCacheArtifact"))
}

val bootJarTask = tasks.named<BootJar>("bootJar") {
    archiveFileName = "store-app.jar"
}

artifacts {
    add(bootJarArtifact.name, bootJarTask)
}

val dbEngine = providers.gradleProperty("dbEngine")
    .map { it.trim().lowercase() }
    .orElse("h2")

val aotCacheEnabled = providers.gradleProperty("aotCache")
    .map { it.trim().equals("true", ignoreCase = true) }
    .orElse(false)

tasks.named<BootRun>("bootRun") {
    val selectedEngine = dbEngine.get()
    val useAotCache = aotCacheEnabled.get()

    jvmArgumentProviders.add(CommandLineArgumentProvider {
        buildList {
            add("-Dapp.db.engine=$selectedEngine")
            if (useAotCache) {
                add("-XX:AOTCache=${aotCache.singleFile.absolutePath}")
            }
        }
    })

    if (useAotCache) {
        // Launch the packaged bootJar so the runtime classpath matches the layout trained in :integration-tests:test.
        dependsOn(bootJarTask, aotCache)
        classpath = files(bootJarTask)
        mainClass = "org.springframework.boot.loader.launch.JarLauncher"
    }
}
