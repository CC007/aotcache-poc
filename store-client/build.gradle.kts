plugins {
    `java-library`
    id("aotcache.java-conventions")
}

dependencies {
    implementation(platform(libs.jackson.bom))
    testImplementation(platform(libs.jackson.bom))

    api(project(":api-contract"))
}
