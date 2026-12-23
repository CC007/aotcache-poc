import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult

plugins {
    `java-library`
    id("aotcache.java-conventions")
}

dependencies {
    api(platform(libs.jackson.bom))

    api(libs.jackson.annotations)
    api(libs.jackson.databind)
    api(libs.jackson.datatype.jsr310)
}

// Resolve as independent compile-time consumers so implementation-only platforms stay hidden.
fun consumerClasspath(name: String) = configurations.create(name) {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}

val jacksonConsumer = consumerClasspath("jacksonContractConsumer")
val persistenceConsumer = consumerClasspath("persistenceContractConsumer")

dependencies {
    add(jacksonConsumer.name, project(":api-contract"))
    // This module is not a direct dependency of api-contract; its version must come from the BOM.
    add(jacksonConsumer.name, "com.fasterxml.jackson.dataformat:jackson-dataformat-yaml")
    add(persistenceConsumer.name, project(":store-persistence"))
    // A persistence consumer supplies its own Spring Boot version.
    add(persistenceConsumer.name, "org.springframework.boot:spring-boot-starter-data-jpa:${libs.versions.spring.boot.get()}")
}

val verifyJacksonContract = tasks.register("verifyJacksonContract") {
    group = "verification"
    doLast {
        val graph = jacksonConsumer.incoming.resolutionResult
        check(graph.allDependencies.none { it is UnresolvedDependencyResult }) {
            "The Jackson consumer dependency graph must resolve"
        }
        val contract = graph.allComponents.single {
            (it.id as? ProjectComponentIdentifier)?.projectPath == ":api-contract"
        }
        val bom = contract.dependencies.filterIsInstance<ResolvedDependencyResult>().singleOrNull {
            val id = it.selected.id as? ModuleComponentIdentifier
            id?.group == "com.fasterxml.jackson" && id.module == "jackson-bom"
        }?.selected
        checkNotNull(bom) { "The api-contract compile variant must export the Jackson BOM" }
        val yaml = bom.dependencies.filterIsInstance<ResolvedDependencyResult>().singleOrNull {
            val id = it.selected.id as? ModuleComponentIdentifier
            it.isConstraint && id?.group == "com.fasterxml.jackson.dataformat" && id.module == "jackson-dataformat-yaml"
        }
        checkNotNull(yaml) { "The Jackson BOM must constrain a downstream Jackson module" }
        check((yaml.selected.id as ModuleComponentIdentifier).version == libs.versions.jackson.get()) {
            "The exported Jackson BOM must align downstream Jackson modules"
        }
    }
}

val verifyPersistenceContract = tasks.register("verifyPersistenceContract") {
    group = "verification"
    doLast {
        val graph = persistenceConsumer.incoming.resolutionResult
        check(graph.allDependencies.none { it is UnresolvedDependencyResult }) {
            "The persistence consumer dependency graph must resolve"
        }
        val modules = graph.allComponents.mapNotNull { it.id as? ModuleComponentIdentifier }
        check(modules.none { it.group == "org.springframework.boot" && it.module == "spring-boot-dependencies" }) {
            "The persistence API must not export the Spring Boot umbrella BOM"
        }
    }
}

tasks.named("check") {
    dependsOn(verifyJacksonContract, verifyPersistenceContract)
}
