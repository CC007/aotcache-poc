plugins {
    `java-library`
    id("aotcache.java-conventions")
}

dependencies {
    implementation(platform(libs.spring.boot.dependencies))
    testImplementation(platform(libs.spring.boot.dependencies))

    api(project(":api-contract"))
    api(libs.spring.boot.starter.data.jpa)

    testRuntimeOnly(libs.h2)
    testRuntimeOnly(libs.byte.buddy.agent)
    testImplementation(libs.spring.boot.starter.test)
}
