package com.example.aotcache.launcher;

/**
 * Unchecked exception thrown when spawning, probing, or finalizing a standalone JVM process fails.
 */
public class ProcessLaunchException extends RuntimeException {

    public ProcessLaunchException(String message) {
        super(message);
    }

    public ProcessLaunchException(String message, Throwable cause) {
        super(message, cause);
    }
}
