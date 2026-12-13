package com.example.aotcache.launcher.helper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * Packages {@link TestHttpServerMain} into a standalone runnable JAR on disk so {@code java -jar}
 * and JVM AOTCache training/consumption work against a real JAR artifact.
 */
public final class TestServerJarBuilder {

    private TestServerJarBuilder() {
    }

    public static Path buildHelperJar(Path targetJar) throws IOException {
        Files.createDirectories(targetJar.toAbsolutePath().normalize().getParent());

        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, TestHttpServerMain.class.getName());

        String resourcePath = TestHttpServerMain.class.getName().replace('.', '/') + ".class";
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(targetJar), manifest);
             InputStream classStream = TestHttpServerMain.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (classStream == null) {
                throw new IllegalStateException("Unable to locate compiled class resource: " + resourcePath);
            }
            JarEntry entry = new JarEntry(resourcePath);
            jos.putNextEntry(entry);
            classStream.transferTo(jos);
            jos.closeEntry();
        }
        return targetJar.toAbsolutePath().normalize();
    }
}
