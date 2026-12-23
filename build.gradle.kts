plugins {
    base
}

tasks.check {
    dependsOn(gradle.includedBuild("build-logic").task(":check"))
}

tasks.register("prepareStoreDb") {
    group = "application"
    description = "Wipes and deterministically seeds the file-backed store database prior to running store-app."
    dependsOn(":store-db-setup:bootRun")
}

tasks.register("perfTest") {
    group = "verification"
    description = "Runs the cold-start AOTCache performance benchmark suite."
    dependsOn(":perf-benchmark:perfTest")
}
