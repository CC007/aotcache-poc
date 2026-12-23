import static org.gradle.testkit.runner.TaskOutcome.FAILED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StaticAnalysisConventionTest {
    @TempDir
    Path projectDir;

    @Test
    void checksRejectViolationsInMainAndTestSourcesAcrossJavaModules() throws IOException {
        var buildLogic = Path.of(System.getProperty("conventions.build.dir")).toString().replace('\\', '/');
        var catalog = Path.of(System.getProperty("conventions.catalog")).toString().replace('\\', '/');
        Files.writeString(projectDir.resolve("gradle.properties"),
                "org.gradle.java.installations.paths=" + System.getProperty("conventions.java.home").replace("\\", "/") + "\n");
        Files.writeString(projectDir.resolve("settings.gradle.kts"), """
                pluginManagement { includeBuild("%s") }
                dependencyResolutionManagement { versionCatalogs { create("libs") { from(files("%s")) } } }
                rootProject.name = "analysis-fixture"
                include("one", "two")
                """.formatted(buildLogic, catalog));
        for (var module : new String[] {"one", "two"}) {
            var moduleDir = Files.createDirectories(projectDir.resolve(module));
            Files.writeString(moduleDir.resolve("build.gradle.kts"), """
                    plugins { id("aotcache.java-conventions") }
                    """);
        }
        var cases = new String[][] {
            {"NullAway", "Object value() { return null; }"},
            {"Var", "int value() { var x = 1; x++; return x; }"},
            {"Varifier", "String value() { String s = new String(); return s; }"},
            {"UnnecessaryFinal", "String value(final String s) { return s; }"},
            {"NonFinalStaticField", "static int count;"}
        };
        for (var module : new String[] {"one", "two"}) {
            for (var sourceSet : new String[] {"main", "test"}) {
                var sourceDir = Files.createDirectories(projectDir.resolve(module + "/src/" + sourceSet + "/java/com/example/aotcache/fixture"));
                var source = sourceDir.resolve("Sample.java");
                for (var testCase : cases) {
                    Files.writeString(source, "package com.example.aotcache.fixture; class Sample { " + testCase[1] + " }");
                    var task = ":" + module + (sourceSet.equals("main") ? ":compileJava" : ":compileTestJava");
                    var result = GradleRunner.create().withProjectDir(projectDir.toFile())
                            .withArguments(task, "--stacktrace").buildAndFail();
                    assertEquals(FAILED, result.task(task).getOutcome(), task + " must fail compilation");
                    assertTrue(result.getOutput().contains("[" + testCase[0] + "]"),
                            () -> task + " did not report " + testCase[0] + ":\n" + result.getOutput());
                    Files.delete(source);
                }
            }
        }
    }
}
