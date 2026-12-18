package com.example.aotcache.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ApiContractPurityTest {

    @Test
    void apiContractSourceContainsStrictlyWireContractTypesAndZeroSimulationOrClientCode() throws IOException {
        Path mainJavaDir = Path.of("src/main/java/com/example/aotcache/contract");
        assertThat(mainJavaDir).exists().isDirectory();

        List<String> sourceFileNames;
        try (Stream<Path> walk = Files.walk(Path.of("src/main/java"))) {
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

        try (Stream<Path> walk = Files.walk(Path.of("src/main/java"))) {
            List<Path> javaFiles = walk.filter(Files::isRegularFile).toList();
            for (Path javaFile : javaFiles) {
                String content = Files.readString(javaFile);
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
