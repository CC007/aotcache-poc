import org.gradle.accessors.dm.LibrariesForLibs

plugins {
    java
}

group = "com.example.aotcache"
version = "0.1.0"

repositories {
    mavenCentral()
}

val libs = the<LibrariesForLibs>()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(27)
    }
}

val asmVersion = libs.versions.asm.get()
val byteBuddyVersion = libs.versions.byte.buddy.get()
val hibernateVersion = libs.versions.hibernate.get()

configurations.configureEach {
    resolutionStrategy.eachDependency {
        when (requested.group) {
            "org.ow2.asm" -> useVersion(asmVersion)
            "net.bytebuddy" -> if (requested.name.startsWith("byte-buddy")) {
                useVersion(byteBuddyVersion)
            }
            "org.hibernate.orm" -> useVersion(hibernateVersion)
        }
    }
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.jqwik)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform {
        includeEngines("junit-jupiter", "jqwik")
    }
    systemProperty("net.bytebuddy.experimental", "true")
    systemProperty("jqwik.database", layout.buildDirectory.file("jqwik-database").get().asFile.absolutePath)
}

tasks.withType<JavaExec>().configureEach {
    systemProperty("net.bytebuddy.experimental", "true")
}
