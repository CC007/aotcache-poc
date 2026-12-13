package com.example.aotcache.launcher;

/**
 * JVM Project Leyden AOTCache execution modes for standalone process launches.
 */
public enum AotMode {
    /**
     * Standard cold start without AOTCache training or consumption flags.
     */
    NONE,

    /**
     * Trains and produces a target {@code .aot} cache artifact on graceful JVM exit.
     * Uses single-command {@code -XX:AOTCacheOutput=<file>} on JDK 26/27+, falling back
     * automatically to two-step {@code -XX:AOTMode=record} + {@code -XX:AOTMode=create}
     * if {@code -XX:AOTCacheOutput} is unsupported by the target Java runtime.
     */
    CREATE_CACHE,

    /**
     * Launches the JVM using an existing, non-empty {@code .aot} cache via {@code -XX:AOTCache=<file>}.
     */
    USE_CACHE
}
