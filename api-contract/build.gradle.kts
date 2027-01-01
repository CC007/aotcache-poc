import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    `java-library`
    id("aotcache.java-conventions")
}

dependencies {
    api(platform(libs.jackson.bom))

    api(libs.jackson.annotations)
    api(libs.jackson.databind)
    api(libs.jackson.datatype.jsr310)
    api(libs.jakarta.validation.api)

    testImplementation(platform(libs.spring.boot.dependencies))
    testImplementation("org.hibernate.validator:hibernate-validator")
}

// Compile as a separate consumer so api versus implementation visibility is exercised.
val contractConsumer = sourceSets.create("contractConsumer")
dependencies {
    add(contractConsumer.implementationConfigurationName, project(":" + project.name))
}

abstract class ContractDependencyCheck : DefaultTask() {
    @get:Input
    abstract val compileModules: ListProperty<String>

    @get:Input
    abstract val runtimeModules: ListProperty<String>

    @TaskAction
    fun verifyDependencies() {
        listOf(compileModules.get(), runtimeModules.get()).forEach { modules ->
            check("jakarta.validation:jakarta.validation-api" in modules) {
                "The consumer must receive the Jakarta Validation API transitively"
            }
            val unexpected = modules.filterNot {
                it == "jakarta.validation:jakarta.validation-api" || it.startsWith("com.fasterxml.jackson")
            }
            check(unexpected.isEmpty()) { "Unexpected contract dependencies: $unexpected" }
        }
    }
}

fun consumerModules(configurationName: String) = configurations.named(configurationName).get()
    .incoming.artifacts.resolvedArtifacts.map { artifacts ->
        artifacts.mapNotNull { it.id.componentIdentifier as? ModuleComponentIdentifier }
            .map { "${it.group}:${it.module}" }.sorted()
    }

tasks.register<ContractDependencyCheck>("checkContractConsumerDependencies") {
    compileModules.set(consumerModules(contractConsumer.compileClasspathConfigurationName))
    runtimeModules.set(consumerModules(contractConsumer.runtimeClasspathConfigurationName))
}

tasks.named("check") {
    dependsOn(tasks.named(contractConsumer.compileJavaTaskName), "checkContractConsumerDependencies")
}
