import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType

plugins {
    java
}

group = "com.example.aotcache"
version = "0.1.0"

repositories {
    mavenCentral()
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
val configuredJavaVersion = providers.gradleProperty("javaVersion")
    .getOrElse("27")
    .toInt()

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(configuredJavaVersion))
    }
}

val asmVersion = libs.findVersion("asm").get().requiredVersion
val byteBuddyVersion = libs.findVersion("byte-buddy").get().requiredVersion
val hibernateVersion = libs.findVersion("hibernate").get().requiredVersion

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
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testImplementation(libs.findLibrary("assertj-core").get())
    testImplementation(libs.findLibrary("jqwik").get())
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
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
    systemProperty("file.encoding", "UTF-8")
    systemProperty("jqwik.database", layout.buildDirectory.file("jqwik-database").get().asFile.absolutePath)
}

tasks.withType<JavaExec>().configureEach {
    systemProperty("net.bytebuddy.experimental", "true")
    systemProperty("file.encoding", "UTF-8")
}
