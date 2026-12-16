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

val javaVersion = providers.gradleProperty("javaVersion")
    .getOrElse("27")
    .toInt()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(javaVersion)
    }
}

dependencies {
    // Upgrade transitive bytecode/ORM libraries to versions supporting Java 27 classfiles (major version 71).
    constraints {
        implementation(libs.asm)
        implementation(libs.asm.analysis)
        implementation(libs.asm.commons)
        implementation(libs.asm.tree)
        implementation(libs.asm.util)
        implementation(libs.byte.buddy)
        implementation(libs.hibernate.core)
        implementation(libs.hibernate.community.dialects)
        testImplementation(libs.byte.buddy.agent)
    }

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
    useJUnitPlatform()
    systemProperty("net.bytebuddy.experimental", "true")
}

tasks.withType<JavaExec>().configureEach {
    systemProperty("net.bytebuddy.experimental", "true")
}
