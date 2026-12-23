plugins {
    `kotlin-dsl`
}

repositories {
    gradlePluginPortal()
    mavenCentral()
}

dependencies {
    implementation(files(libs.javaClass.superclass.protectionDomain.codeSource.location))
    implementation(libs.errorprone.gradle.plugin)
    testImplementation(gradleTestKit())
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

val fixtureJava = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(27)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("conventions.java.home", fixtureJava.get().metadata.installationPath.asFile.absolutePath)
    systemProperty("conventions.build.dir", projectDir.absolutePath)
    systemProperty("conventions.catalog", file("../gradle/libs.versions.toml").absolutePath)
}
