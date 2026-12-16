package com.example.aotcache.contract;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExecutionBranchAndHeadersTest {

    @Test
    void apiHeaderConstantsMatchSpecification() {
        assertThat(ApiHeaders.EXECUTION_BRANCH).isEqualTo("X-Execution-Branch");
        assertThat(ApiHeaders.IDEMPOTENCY_KEY).isEqualTo("Idempotency-Key");
    }

    @Test
    void databaseEngineBuildSwitchingEnumDoesNotExistInApiContract() {
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.DatabaseEngine"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void executionBranchCoversAllArchitecturalBranchesAndCategories() {
        Set<ExecutionBranch> allBranches = EnumSet.allOf(ExecutionBranch.class);
        assertThat(allBranches).containsExactlyInAnyOrder(
                // Catalog
                ExecutionBranch.CATALOG_FAST_HOT_LIST,
                ExecutionBranch.CATALOG_FILTERED_SORTED,
                ExecutionBranch.PRODUCT_DETAIL_ACTIVE,
                ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED,
                ExecutionBranch.PRODUCT_NOT_FOUND,
                // Pricing
                ExecutionBranch.QUOTE_STANDARD,
                ExecutionBranch.QUOTE_VIP_TIER,
                ExecutionBranch.QUOTE_PROMO_APPLIED,
                ExecutionBranch.QUOTE_BULK_DISCOUNT,
                ExecutionBranch.QUOTE_PROMO_REJECTED,
                // Inventory
                ExecutionBranch.INVENTORY_IN_STOCK,
                ExecutionBranch.INVENTORY_LOW_STOCK_ALERT,
                ExecutionBranch.RESERVE_FULL,
                ExecutionBranch.RESERVE_PARTIAL_ALLOWED,
                ExecutionBranch.RESERVE_OUT_OF_STOCK,
                // Orders
                ExecutionBranch.ORDER_CREATED_STANDARD,
                ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP,
                ExecutionBranch.ORDER_IDEMPOTENT_REPLAY,
                ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                ExecutionBranch.ORDER_VALIDATION_ERROR,
                ExecutionBranch.ORDER_FOUND,
                ExecutionBranch.ORDER_NOT_FOUND
        );

        assertThat(ExecutionBranch.byCategory(BranchCategory.CATALOG)).hasSize(5);
        assertThat(ExecutionBranch.byCategory(BranchCategory.PRICING)).hasSize(5);
        assertThat(ExecutionBranch.byCategory(BranchCategory.INVENTORY)).hasSize(5);
        assertThat(ExecutionBranch.byCategory(BranchCategory.ORDERS)).hasSize(7);

        assertThat(ExecutionBranch.PRODUCT_NOT_FOUND.isErrorBranch()).isTrue();
        assertThat(ExecutionBranch.QUOTE_PROMO_REJECTED.expectedHttpStatus()).isEqualTo(422);
        assertThat(ExecutionBranch.RESERVE_OUT_OF_STOCK.expectedHttpStatus()).isEqualTo(409);
        assertThat(ExecutionBranch.ORDER_VALIDATION_ERROR.expectedHttpStatus()).isEqualTo(400);
        assertThat(ExecutionBranch.ORDER_CREATED_STANDARD.isErrorBranch()).isFalse();
    }

    @Test
    void executionBranchHeaderParsingWorksAndRejectsUnknownValues() {
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            assertThat(ExecutionBranch.fromHeaderValue(branch.name())).isEqualTo(branch);
            assertThat(ExecutionBranch.fromHeaderValue(" " + branch.name().toLowerCase() + " ")).isEqualTo(branch);
        }
        assertThatThrownBy(() -> ExecutionBranch.fromHeaderValue(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExecutionBranch.fromHeaderValue("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExecutionBranch.fromHeaderValue("UNKNOWN_BRANCH"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
