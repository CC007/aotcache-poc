plugins {
    base
}

tasks.register("perfTest") {
    group = "verification"
    description = "Runs the cold-start AOTCache performance benchmark suite."
    dependsOn(":perf-benchmark:perfTest")
}
