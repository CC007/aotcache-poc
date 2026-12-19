import org.gradle.jvm.tasks.Jar
import org.springframework.boot.gradle.tasks.bundling.BootJar
import org.springframework.boot.gradle.tasks.run.BootRun

plugins {
    `java-library`
    id("aotcache.java-conventions")
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(platform(libs.spring.boot.dependencies))
    testImplementation(platform(libs.spring.boot.dependencies))

    implementation(project(":api-contract"))
    implementation(project(":store-persistence"))
    implementation(libs.spring.boot.starter.data.jpa)
    implementation(libs.hibernate.community.dialects)
    implementation(libs.h2)
    implementation(libs.sqlite.jdbc)

    testRuntimeOnly(libs.byte.buddy.agent)
    testImplementation(libs.spring.boot.starter.test)
}

tasks.named<BootJar>("bootJar") {
    enabled = false
}

tasks.named<Jar>("jar") {
    archiveClassifier = ""
}

val defaultStoreDbDir = rootProject.layout.buildDirectory.dir("data/store-db")

tasks.named<BootRun>("bootRun") {
    description = "Wipes and deterministically seeds the file-backed store database prior to running store-app."
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--store.db.dir=${defaultStoreDbDir.get().asFile.absolutePath}")
    })
}
