import net.ltgt.gradle.errorprone.CheckSeverity
import net.ltgt.gradle.errorprone.errorprone
import org.gradle.accessors.dm.LibrariesForLibs

plugins {
    java
    id("net.ltgt.errorprone")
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

dependencies {
    errorprone(libs.errorprone.core)
    errorprone(libs.nullaway)

    compileOnly(libs.jspecify)
    testCompileOnly(libs.jspecify)
    compileOnly(libs.errorprone.annotations)
    testCompileOnly(libs.errorprone.annotations)

    plugins.withId("java-library") {
        add("compileOnlyApi", libs.jspecify)
    }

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
    options.compilerArgs.addAll(
        listOf(
            "-parameters",
            "-XDaddTypeAnnotationsToSymbol=true",
            "--should-stop=ifError=FLOW",
        ),
    )
    options.errorprone {
        check("NullAway", CheckSeverity.ERROR)
        option("NullAway:AnnotatedPackages", "com.example.aotcache")
        option("NullAway:JSpecifyMode", "true")
        option(
            "NullAway:ExcludedFieldAnnotations",
            listOf(
                "org.springframework.beans.factory.annotation.Autowired",
                "org.springframework.test.context.bean.override.mockito.MockitoBean",
                "org.junit.jupiter.api.io.TempDir",
                "org.mockito.Mock",
            ).joinToString(","),
        )
        option(
            "NullAway:CustomInitializerAnnotations",
            listOf(
                "org.junit.jupiter.api.BeforeEach",
                "org.junit.jupiter.api.BeforeAll",
            ).joinToString(","),
        )
        check("Var", CheckSeverity.ERROR)
        check("Varifier", CheckSeverity.ERROR)
        check("UnnecessaryFinal", CheckSeverity.ERROR)
        check("NonFinalStaticField", CheckSeverity.ERROR)
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("net.bytebuddy.experimental", "true")
}

tasks.withType<JavaExec>().configureEach {
    systemProperty("net.bytebuddy.experimental", "true")
}
