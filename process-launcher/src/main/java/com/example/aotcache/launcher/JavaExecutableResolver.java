package com.example.aotcache.launcher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/**
 * Resolves the Java launcher binary used to spawn standalone JVM processes.
 *
 * <p>Resolution priority:
 * <ol>
 *   <li>Explicit toolchain/launcher system properties ({@code java.executable}, {@code toolchain.java.executable},
 *       or {@code aotcache.java.executable})</li>
 *   <li>{@code JAVA_HOME} environment variable</li>
 *   <li>{@code ProcessHandle.current().info().command()}</li>
 *   <li>{@code java.home} system property</li>
 * </ol>
 */
public final class JavaExecutableResolver {

    public static final String JAVA_EXECUTABLE_PROPERTY = "java.executable";
    public static final String TOOLCHAIN_JAVA_EXECUTABLE_PROPERTY = "toolchain.java.executable";
    public static final String AOTCACHE_JAVA_EXECUTABLE_PROPERTY = "aotcache.java.executable";

    private JavaExecutableResolver() {
    }

    /**
     * Resolves the Java executable path using current system properties, environment, and process info.
     */
    public static Path resolveDefault() {
        return resolve(
                System.getProperties(),
                System.getenv(),
                ProcessHandle.current().info().command()
        );
    }

    static Path resolve(
            Map<?, ?> systemProperties,
            Map<String, String> environment,
            Optional<String> currentProcessCommand
    ) {
        for (String key : new String[]{
                JAVA_EXECUTABLE_PROPERTY,
                TOOLCHAIN_JAVA_EXECUTABLE_PROPERTY,
                AOTCACHE_JAVA_EXECUTABLE_PROPERTY
        }) {
            Object raw = systemProperties.get(key);
            if (raw != null && !raw.toString().isBlank()) {
                Path candidate = Path.of(raw.toString().trim()).toAbsolutePath().normalize();
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
            }
        }

        String javaHomeEnv = environment.get("JAVA_HOME");
        if (javaHomeEnv != null && !javaHomeEnv.isBlank()) {
            Optional<Path> fromEnv = resolveFromJavaHome(Path.of(javaHomeEnv.trim()));
            if (fromEnv.isPresent()) {
                return fromEnv.get();
            }
        }

        if (currentProcessCommand.isPresent() && !currentProcessCommand.get().isBlank()) {
            Path candidate = Path.of(currentProcessCommand.get().trim()).toAbsolutePath().normalize();
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }

        Object javaHomeProp = systemProperties.get("java.home");
        if (javaHomeProp != null && !javaHomeProp.toString().isBlank()) {
            Optional<Path> fromProp = resolveFromJavaHome(Path.of(javaHomeProp.toString().trim()));
            if (fromProp.isPresent()) {
                return fromProp.get();
            }
        }

        throw new ProcessLaunchException(
                "Unable to resolve Java executable from launcher properties, JAVA_HOME, ProcessHandle, or java.home");
    }

    public static Optional<Path> resolveFromJavaHome(Path javaHome) {
        Path normalized = javaHome.toAbsolutePath().normalize();
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        Path primary = normalized.resolve("bin").resolve(windows ? "java.exe" : "java");
        if (Files.isRegularFile(primary)) {
            return Optional.of(primary);
        }
        Path secondary = normalized.resolve("bin").resolve(windows ? "java" : "java.exe");
        if (Files.isRegularFile(secondary)) {
            return Optional.of(secondary);
        }
        return Optional.empty();
    }
}
