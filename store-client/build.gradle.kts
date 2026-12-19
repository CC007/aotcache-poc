plugins {
    `java-library`
    id("aotcache.java-conventions")
}

dependencies {
    api(project(":api-contract"))
}
