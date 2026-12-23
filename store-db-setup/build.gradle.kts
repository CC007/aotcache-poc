import org.springframework.boot.gradle.tasks.bundling.BootJar
import org.springframework.boot.gradle.tasks.run.BootRun

plugins {
    id("aotcache.java-conventions")
    alias(libs.plugins.spring.boot)
}

val dbSetupBootJarArtifact = configurations.create("dbSetupBootJarArtifact") {
    isCanBeConsumed = true
    isCanBeResolved = false
}

dependencies {
    implementation(platform(libs.spring.boot.dependencies))
    testImplementation(platform(libs.spring.boot.dependencies))

    implementation(project(":api-contract"))
    implementation(project(":store-persistence"))
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.hibernate.community.dialects)
    runtimeOnly(libs.h2)
    runtimeOnly(libs.sqlite.jdbc)

    testRuntimeOnly(libs.byte.buddy.agent)
    testImplementation(libs.spring.boot.starter.test)
}

val bootJarTask = tasks.named<BootJar>("bootJar") {
    archiveFileName = "store-db-setup.jar"
}

artifacts {
    add(dbSetupBootJarArtifact.name, bootJarTask)
}

tasks.named<Test>("test") {
    dependsOn(bootJarTask)
    inputs.file(bootJarTask.flatMap { it.archiveFile })
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dstore.db.setup.jar=${bootJarTask.get().archiveFile.get().asFile.absolutePath}")
    })
}

val defaultStoreDbDir = rootProject.layout.buildDirectory.dir("data/store-db")

tasks.named<BootRun>("bootRun") {
    description = "Wipes and deterministically seeds the file-backed store database prior to running store-app."
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--store.db.dir=${defaultStoreDbDir.get().asFile.absolutePath}")
    })
}
