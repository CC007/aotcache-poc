package com.example.aotcache.client.workload;

import com.example.aotcache.contract.BranchCategory;
import com.example.aotcache.contract.ExecutionBranch;

import java.util.Objects;

/**
 * Single sampled workload step pairing a sequence index, expected {@link ExecutionBranch},
 * {@link BranchScenarioTemplate}, and concrete {@link ScenarioRequest}.
 */
public record SampledBranchScenario(
        long sequenceNumber,
        ExecutionBranch branch,
        BranchScenarioTemplate template,
        ScenarioRequest request
) {

    public SampledBranchScenario {
        if (sequenceNumber < 0) {
            throw new IllegalArgumentException("sequenceNumber must be >= 0: " + sequenceNumber);
        }
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(request, "request");
        if (template.branch() != branch) {
            throw new IllegalArgumentException(
                    "Template branch " + template.branch() + " does not match sampled branch " + branch);
        }
    }

    public BranchCategory category() {
        return branch.category();
    }
}
