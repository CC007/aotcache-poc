plugins {
    `java-library`
    id("aotcache.java-conventions")
}

dependencies {
    api(project(":api-contract"))
}

val java27Launcher = javaToolchains.launcherFor(java.toolchain)

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Djava.executable=${java27Launcher.get().executablePath.asFile.absolutePath}")
    })
}
