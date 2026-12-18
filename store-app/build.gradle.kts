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

val dbSetupRuntime = configurations.create("dbSetupRuntime") {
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

    dbSetupRuntime(project(":store-db-setup"))

    testImplementation(project(":store-db-setup"))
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

val defaultStoreDbDir = layout.buildDirectory.dir("data/store-db")

val prepareStoreDb = tasks.register<JavaExec>("prepareStoreDb") {
    group = "application"
    description = "Wipes and deterministically seeds the file-backed store database prior to running store-app."
    classpath = dbSetupRuntime
    mainClass = "com.example.aotcache.dbsetup.StoreDatabasePreparerMain"
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--store.db.dir=${defaultStoreDbDir.get().asFile.absolutePath}")
    })
}

tasks.named<BootRun>("bootRun") {
    dependsOn(prepareStoreDb)
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--store.db.dir=${defaultStoreDbDir.get().asFile.absolutePath}")
    })
    if (providers.gradleProperty("aotCache").orNull.toBoolean()) {
        // Launch the packaged bootJar so the runtime classpath matches the layout trained in :integration-tests:test.
        dependsOn(bootJarTask, aotCache)
        classpath = files(bootJarTask)
        mainClass = "org.springframework.boot.loader.launch.JarLauncher"
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            listOf("-XX:AOTCache=${aotCache.singleFile.absolutePath}")
        })
    }
}
