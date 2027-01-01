package com.example.aotcache.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;

/** Child JVM fixture for exercising process timeout and interruption. */
public enum FakeSetupProcess {
    ; // no instance

    public static void main(String[] args) throws Exception {
        var dataDir = Path.of(args[0].substring("--store.db.dir=".length()));
        var root = dataDir.getParent().getParent();
        Files.writeString(root.resolve("child.pid"), Long.toString(ProcessHandle.current().pid()));
        System.out.println("fake setup running");
        System.out.flush();
        Thread.sleep(60_000);
    }
}
