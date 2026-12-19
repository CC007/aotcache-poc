package com.example.aotcache.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApiContractPurityTest {

    @Test
    void apiContractBuildScriptExposesJacksonBomOnApiForContractConsumers() throws IOException {
        var buildScriptPath = Path.of("build.gradle.kts");
        assertThat(buildScriptPath).exists().isRegularFile();

        var buildScript = Files.readString(buildScriptPath);
        assertThat(buildScript)
                .contains("api(platform(libs.jackson.bom))")
                .doesNotContain("implementation(platform(libs.jackson.bom))")
                .doesNotContain("api(enforcedPlatform(");
    }

    @Test
    void nonJacksonOriginatingWorkspaceBuildScriptsAvoidApiPlatformLeakage() throws IOException {
        var workspaceRoot = Path.of("..").normalize();
        List<Path> buildScripts;
        try (var walk = Files.walk(workspaceRoot, 2)) {
            buildScripts = walk
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equals("build.gradle.kts"))
                    .sorted()
                    .toList();
        }

        assertThat(buildScripts).isNotEmpty();
        var apiContractBuildScript = Path.of("build.gradle.kts").toAbsolutePath().normalize();
        for (var script : buildScripts) {
            var normalized = script.toAbsolutePath().normalize();
            var content = Files.readString(normalized);
            assertThat(content)
                    .as("Build script %s must not use enforcedPlatform on api()", workspaceRoot.relativize(script))
                    .doesNotContain("api(enforcedPlatform(");
            if (!normalized.equals(apiContractBuildScript)) {
                assertThat(content)
                        .as("Build script %s must not expose umbrella BOM platforms on api()",
                                workspaceRoot.relativize(script))
                        .doesNotContain("api(platform(");
            }
        }
    }

    @Test
    void apiContractSourceContainsStrictlyWireContractTypesAndZeroSimulationOrClientCode() throws IOException {
        var mainJavaDir = Path.of("src/main/java/com/example/aotcache/contract");
        assertThat(mainJavaDir).exists().isDirectory();

        List<String> sourceFileNames;
        try (var walk = Files.walk(Path.of("src/main/java"))) {
            sourceFileNames = walk
                    .filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .sorted()
                    .toList();
        }

        assertThat(sourceFileNames)
                .isNotEmpty()
                .doesNotContain(
                        "BranchDistributionSpec.java",
                        "BranchScenarioTemplate.java",
                        "BranchDistributionValidator.java",
                        "StoreApiClient.java",
                        "DatabaseEngine.java"
                );

        try (var walk = Files.walk(Path.of("src/main/java"))) {
            var javaFiles = walk.filter(Files::isRegularFile).toList();
            for (var javaFile : javaFiles) {
                var content = Files.readString(javaFile);
                assertThat(content)
                        .as("Wire contract file %s must remain free of Spring/JPA/HTTP-client/jqwik imports",
                                javaFile.getFileName())
                        .doesNotContain(
                                "import org.springframework.",
                                "import jakarta.persistence.",
                                "import java.net.http.",
                                "import net.jqwik."
                        );
            }
        }
    }
}
