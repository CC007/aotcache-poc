package com.example.aotcache.integration;

import java.nio.file.Files;
import java.nio.file.Path;

/** Executed in a separate JVM by the harness failure-path tests. */
public class ChildFixture {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "success" -> System.out.println("setup complete");
            case "failure" -> {
                System.out.println("intentional setup failure");
                System.exit(23);
            }
            case "exit" -> {
                System.out.println("intentional server exit");
                System.exit(42);
            }
            case "hang" -> {
                Files.writeString(Path.of(args[1]), Long.toString(ProcessHandle.current().pid()));
                System.out.println("waiting indefinitely");
                Thread.sleep(120_000);
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
