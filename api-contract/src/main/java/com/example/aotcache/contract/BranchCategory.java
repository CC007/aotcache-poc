package com.example.aotcache.contract;

/**
 * High-level functional domain categories with target traffic distribution weights.
 */
public enum BranchCategory {

    CATALOG(0.70),
    PRICING(0.15),
    INVENTORY(0.08),
    ORDERS(0.07);

    private final double targetDomainWeight;

    BranchCategory(double targetDomainWeight) {
        this.targetDomainWeight = targetDomainWeight;
    }

    public double targetDomainWeight() {
        return targetDomainWeight;
    }
}
