package com.example.aotcache.contract;

/**
 * High-level business domains grouping {@link ExecutionBranch} paths.
 */
public enum BranchDomain {

    CATALOG(BranchCategory.CATALOG),
    PRICING(BranchCategory.PRICING),
    INVENTORY(BranchCategory.INVENTORY),
    ORDERS(BranchCategory.ORDERS);

    private final BranchCategory category;

    BranchDomain(BranchCategory category) {
        this.category = category;
    }

    public BranchCategory toCategory() {
        return category;
    }

    public double targetDomainWeight() {
        return category.targetDomainWeight();
    }

    public static BranchDomain fromCategory(BranchCategory category) {
        return switch (category) {
            case CATALOG -> CATALOG;
            case PRICING -> PRICING;
            case INVENTORY -> INVENTORY;
            case ORDERS -> ORDERS;
        };
    }
}
