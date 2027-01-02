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
    testImplementation(libs.hibernate.validator)
}

// Compile as a separate consumer so api versus implementation visibility is exercised.
val contractConsumer = sourceSets.create("contractConsumer")
dependencies {
    add(contractConsumer.implementationConfigurationName, project(":" + project.name))
}

tasks.named("check") {
    dependsOn(tasks.named(contractConsumer.compileJavaTaskName))
}
