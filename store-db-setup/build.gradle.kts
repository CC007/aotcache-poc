plugins {
    application
    `java-library`
    id("aotcache.java-conventions")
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

application {
    mainClass = "com.example.aotcache.dbsetup.StoreDatabasePreparerMain"
}

val defaultStoreDbDir = rootProject.layout.buildDirectory.dir("data/store-db")

tasks.register<JavaExec>("prepareStoreDb") {
    group = "application"
    description = "Wipes and deterministically seeds the file-backed store database prior to running store-app."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = application.mainClass
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--store.db.dir=${defaultStoreDbDir.get().asFile.absolutePath}")
    })
}
