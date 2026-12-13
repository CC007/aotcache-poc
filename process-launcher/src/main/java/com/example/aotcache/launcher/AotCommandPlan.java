package com.example.aotcache.launcher;

import java.util.List;
import java.util.Objects;

/**
 * Resolved CLI command lines for launching a standalone JVM process and (optionally) executing
 * a post-exit two-step AOTCache creation command.
 */
public record AotCommandPlan(
        AotMode aotMode,
        boolean twoStepFallback,
        List<String> primaryCommand,
        List<String> postExitCreateCommand
) {

    public AotCommandPlan {
        Objects.requireNonNull(aotMode, "aotMode must not be null");
        primaryCommand = List.copyOf(Objects.requireNonNull(primaryCommand, "primaryCommand must not be null"));
        postExitCreateCommand = postExitCreateCommand == null ? List.of() : List.copyOf(postExitCreateCommand);
    }

    public boolean requiresPostExitCreateStep() {
        return twoStepFallback && !postExitCreateCommand.isEmpty();
    }
}
