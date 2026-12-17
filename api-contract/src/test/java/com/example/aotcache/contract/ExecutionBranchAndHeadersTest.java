package com.example.aotcache.contract;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExecutionBranchAndHeadersTest {

    @Test
    void apiHeaderAndPathConstantsMatchSpecification() {
        assertThat(ApiHeaders.EXECUTION_BRANCH).isEqualTo("X-Execution-Branch");
        assertThat(ApiHeaders.IDEMPOTENCY_KEY).isEqualTo("Idempotency-Key");
        assertThat(ApiHeaders.PRODUCTS_PATH).isEqualTo(ApiPaths.PRODUCTS);
        assertThat(ApiHeaders.PRODUCT_DETAIL_PATH_TEMPLATE).isEqualTo(ApiPaths.PRODUCT_BY_SKU_TEMPLATE);
        assertThat(ApiHeaders.PRICING_QUOTE_PATH).isEqualTo(ApiPaths.PRICING_QUOTE);
        assertThat(ApiHeaders.INVENTORY_STATUS_PATH_TEMPLATE).isEqualTo(ApiPaths.INVENTORY_BY_SKU_TEMPLATE);
        assertThat(ApiHeaders.INVENTORY_RESERVE_PATH).isEqualTo(ApiPaths.INVENTORY_RESERVE);
        assertThat(ApiHeaders.ORDERS_PATH).isEqualTo(ApiPaths.ORDERS);
        assertThat(ApiHeaders.ORDER_DETAIL_PATH_TEMPLATE).isEqualTo(ApiPaths.ORDER_BY_ID_TEMPLATE);
        assertThat(ApiHeaders.HEALTH_PATH).isEqualTo(ApiPaths.HEALTH);
        assertThat(ApiPaths.ACTUATOR_HEALTH).isEqualTo("/actuator/health");
        assertThat(ApiPaths.ACTUATOR_SHUTDOWN).isEqualTo("/actuator/shutdown");

        assertThat(ApiPaths.productBySku("SKU HOT/01")).isEqualTo("/api/products/SKU%20HOT%2F01");
        assertThat(ApiPaths.inventoryBySku("SKU-01")).isEqualTo("/api/inventory/SKU-01");
        assertThat(ApiPaths.orderById("ord-1001")).isEqualTo("/api/orders/ord-1001");
        assertThatThrownBy(() -> ApiPaths.productBySku("  "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void databaseEngineSpringAndWorkloadSimulationClassesDoNotExistInApiContract() {
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.DatabaseEngine"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.BranchDistributionSpec"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.BranchScenarioTemplate"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.StoreApiClient"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("org.springframework.boot.SpringApplication"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("org.springframework.web.bind.annotation.RestController"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void customerTierDefinesStandardVipAndPlatinumOnly() {
        assertThat(CustomerTier.values()).containsExactly(
                CustomerTier.STANDARD,
                CustomerTier.VIP,
                CustomerTier.PLATINUM
        );
        assertThat(CustomerTier.STANDARD.isLoyaltyTier()).isFalse();
        assertThat(CustomerTier.VIP.isLoyaltyTier()).isTrue();
        assertThat(CustomerTier.PLATINUM.isLoyaltyTier()).isTrue();
    }

    @Test
    void executionBranchCoversAll20ArchitecturalBranchesGroupedFivePerCategory() {
        Set<ExecutionBranch> allBranches = EnumSet.allOf(ExecutionBranch.class);
        assertThat(allBranches).hasSize(20).containsExactlyInAnyOrder(
                // Catalog (5)
                ExecutionBranch.CATALOG_FAST_HOT_LIST,
                ExecutionBranch.CATALOG_FILTERED_SORTED,
                ExecutionBranch.PRODUCT_DETAIL_ACTIVE,
                ExecutionBranch.PRODUCT_DETAIL_DISCONTINUED,
                ExecutionBranch.PRODUCT_NOT_FOUND,
                // Pricing (5)
                ExecutionBranch.QUOTE_STANDARD,
                ExecutionBranch.QUOTE_VIP_TIER,
                ExecutionBranch.QUOTE_PROMO_APPLIED,
                ExecutionBranch.QUOTE_BULK_DISCOUNT,
                ExecutionBranch.QUOTE_PROMO_REJECTED,
                // Inventory (5)
                ExecutionBranch.INVENTORY_IN_STOCK,
                ExecutionBranch.INVENTORY_LOW_STOCK_ALERT,
                ExecutionBranch.RESERVE_FULL,
                ExecutionBranch.RESERVE_PARTIAL_ALLOWED,
                ExecutionBranch.RESERVE_OUT_OF_STOCK,
                // Orders (5)
                ExecutionBranch.ORDER_CREATED_STANDARD,
                ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP,
                ExecutionBranch.ORDER_IDEMPOTENT_REPLAY,
                ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK,
                ExecutionBranch.ORDER_VALIDATION_ERROR
        );

        assertThat(ExecutionBranch.byCategory(BranchCategory.CATALOG)).hasSize(5);
        assertThat(ExecutionBranch.byCategory(BranchCategory.PRICING)).hasSize(5);
        assertThat(ExecutionBranch.byCategory(BranchCategory.INVENTORY)).hasSize(5);
        assertThat(ExecutionBranch.byCategory(BranchCategory.ORDERS)).hasSize(5);

        assertThat(ExecutionBranch.PRODUCT_NOT_FOUND.isErrorBranch()).isTrue();
        assertThat(ExecutionBranch.PRODUCT_NOT_FOUND.isSuccessStatus()).isFalse();
        assertThat(ExecutionBranch.QUOTE_PROMO_REJECTED.expectedHttpStatus()).isEqualTo(422);
        assertThat(ExecutionBranch.RESERVE_OUT_OF_STOCK.expectedHttpStatus()).isEqualTo(409);
        assertThat(ExecutionBranch.ORDER_VALIDATION_ERROR.expectedHttpStatus()).isEqualTo(400);
        assertThat(ExecutionBranch.ORDER_CREATED_STANDARD.isErrorBranch()).isFalse();
        assertThat(ExecutionBranch.ORDER_CREATED_STANDARD.isSuccessStatus()).isTrue();
    }

    @Test
    void executionBranchHeaderParsingWorksAndRejectsUnknownValues() {
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            assertThat(ExecutionBranch.fromHeaderValue(branch.headerValue())).isEqualTo(branch);
            assertThat(ExecutionBranch.fromHeaderValue(" " + branch.name().toLowerCase() + " ")).isEqualTo(branch);
            assertThat(ExecutionBranch.findByHeaderValue(branch.headerValue())).contains(branch);
            assertThat(branch.endpointPattern()).isEqualTo(branch.endpointTemplate());
        }
        assertThat(ExecutionBranch.findByHeaderValue(null)).isEmpty();
        assertThat(ExecutionBranch.findByHeaderValue("   ")).isEmpty();
        assertThat(ExecutionBranch.findByHeaderValue("UNKNOWN_BRANCH")).isEmpty();
        assertThatThrownBy(() -> ExecutionBranch.fromHeaderValue(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExecutionBranch.fromHeaderValue("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExecutionBranch.fromHeaderValue("UNKNOWN_BRANCH"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
