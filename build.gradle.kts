plugins {
    base
}

group = "com.example.aotcache"
version = "0.1.0"

tasks.named<Wrapper>("wrapper") {
    gradleVersion = "9.9.4"
    distributionType = Wrapper.DistributionType.BIN
}

tasks.register("perfTest") {
    group = "verification"
    description = "Runs the cold-start AOTCache performance benchmark suite."
    dependsOn(":perf-benchmark:perfTest")
}
