plugins {
    `java-library`
    id("aotcache.java-conventions")
}

dependencies {
    api(platform(libs.jackson.bom))
    testImplementation(platform(libs.jackson.bom))
    api(libs.jackson.annotations)
    api(libs.jackson.databind)
    api(libs.jackson.datatype.jsr310)
}
