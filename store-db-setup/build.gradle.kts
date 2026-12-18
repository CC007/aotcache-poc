plugins {
    `java-library`
    id("aotcache.java-conventions")
}

dependencies {
    implementation(project(":api-contract"))
    implementation(libs.h2)
    implementation(libs.sqlite.jdbc)

    testImplementation(libs.hibernate.core)
    testImplementation(libs.hibernate.community.dialects)
}
