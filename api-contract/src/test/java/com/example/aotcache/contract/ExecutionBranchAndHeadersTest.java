package com.example.aotcache.contract;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExecutionBranchAndHeadersTest {

    @Test
    void apiHeaderPathAndJsonHoldersAreZeroInstanceEnumsMatchingSpecification() {
        assertThat(ApiHeaders.class.isEnum()).isTrue();
        assertThat(ApiHeaders.values()).isEmpty();
        assertThat(ApiPaths.class.isEnum()).isTrue();
        assertThat(ApiPaths.values()).isEmpty();
        assertThat(ContractJson.class.isEnum()).isTrue();
        assertThat(ContractJson.values()).isEmpty();

        assertThat(ApiHeaders.EXECUTION_BRANCH).isEqualTo("X-Execution-Branch");
        assertThat(ApiHeaders.IDEMPOTENCY_KEY).isEqualTo("Idempotency-Key");

        List<String> headerConstantNames = Arrays.stream(ApiHeaders.class.getDeclaredFields())
                .filter(field -> !field.isSynthetic()
                        && Modifier.isPublic(field.getModifiers())
                        && Modifier.isStatic(field.getModifiers()))
                .map(Field::getName)
                .toList();
        assertThat(headerConstantNames).containsExactlyInAnyOrder("EXECUTION_BRANCH", "IDEMPOTENCY_KEY");

        assertThat(ApiPaths.PRODUCTS).isEqualTo("/api/products");
        assertThat(ApiPaths.PRODUCT_BY_SKU_TEMPLATE).isEqualTo("/api/products/{sku}");
        assertThat(ApiPaths.PRICING_QUOTE).isEqualTo("/api/pricing/quote");
        assertThat(ApiPaths.INVENTORY_BY_SKU_TEMPLATE).isEqualTo("/api/inventory/{sku}");
        assertThat(ApiPaths.INVENTORY_RESERVE).isEqualTo("/api/inventory/reserve");
        assertThat(ApiPaths.ORDERS).isEqualTo("/api/orders");
        assertThat(ApiPaths.ORDER_BY_ID_TEMPLATE).isEqualTo("/api/orders/{orderId}");
        assertThat(ApiPaths.HEALTH).isEqualTo("/api/health");
        assertThat(ApiPaths.ACTUATOR_HEALTH).isEqualTo("/actuator/health");
        assertThat(ApiPaths.ACTUATOR_SHUTDOWN).isEqualTo("/actuator/shutdown");

        assertThat(ApiPaths.productBySku("SKU HOT/01")).isEqualTo("/api/products/SKU%20HOT%2F01");
        assertThat(ApiPaths.inventoryBySku("SKU-01")).isEqualTo("/api/inventory/SKU-01");
        assertThat(ApiPaths.orderById("ord-1001")).isEqualTo("/api/orders/ord-1001");
        assertThatThrownBy(() -> ApiPaths.productBySku("  "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void databaseEngineSpringWorkloadSimulationAndSupersededLegacyDtosDoNotExistInApiContract() {
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.DatabaseEngine"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.BranchDistributionSpec"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.BranchScenarioTemplate"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.StoreApiClient"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.OrderCreateRequest"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.QuoteRequest"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.QuoteResponse"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.example.aotcache.contract.QuoteLineItemRequest"))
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
        assertThat(CustomerTier.STANDARD.isVipOrHigher()).isFalse();
        assertThat(CustomerTier.VIP.isVipOrHigher()).isTrue();
        assertThat(CustomerTier.PLATINUM.isVipOrHigher()).isTrue();
    }

    @Test
    void executionBranchCoversAll22ArchitecturalBranches() {
        Set<ExecutionBranch> allBranches = EnumSet.allOf(ExecutionBranch.class);
        assertThat(allBranches).hasSize(22).containsExactlyInAnyOrder(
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
                // Orders (7)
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
        assertThat(ExecutionBranch.PRODUCT_NOT_FOUND.isSuccessStatus()).isFalse();
        assertThat(ExecutionBranch.QUOTE_PROMO_REJECTED.expectedHttpStatus()).isEqualTo(422);
        assertThat(ExecutionBranch.RESERVE_OUT_OF_STOCK.expectedHttpStatus()).isEqualTo(409);
        assertThat(ExecutionBranch.ORDER_VALIDATION_ERROR.expectedHttpStatus()).isEqualTo(400);
        assertThat(ExecutionBranch.ORDER_CREATED_STANDARD.isErrorBranch()).isFalse();
        assertThat(ExecutionBranch.ORDER_CREATED_STANDARD.isSuccessStatus()).isTrue();
    }

    @Test
    void orderLookupBranchesDescribeGetAndExpectedStatuses() {
        var found = ExecutionBranch.ORDER_FOUND;
        var notFound = ExecutionBranch.ORDER_NOT_FOUND;
        for (var branch : List.of(found, notFound)) {
            assertThat(branch.category()).isEqualTo(BranchCategory.ORDERS);
            assertThat(branch.httpMethod()).isEqualTo("GET");
            assertThat(branch.endpointTemplate()).isEqualTo(ApiPaths.ORDER_BY_ID_TEMPLATE);
        }
        assertThat(found.expectedHttpStatus()).isEqualTo(200);
        assertThat(found.isSuccessStatus()).isTrue();
        assertThat(notFound.expectedHttpStatus()).isEqualTo(404);
        assertThat(notFound.isErrorBranch()).isTrue();
    }

    @Test
    void executionBranchOptionalHeaderLookupFindsKnownBranchesAndReturnsEmptyForBlankOrUnknown() {
        for (ExecutionBranch branch : ExecutionBranch.values()) {
            assertThat(ExecutionBranch.findByHeaderValue(branch.headerValue())).contains(branch);
            assertThat(ExecutionBranch.findByHeaderValue(" " + branch.name().toLowerCase() + " ")).contains(branch);
            assertThat(branch.endpointTemplate()).startsWith("/api/");
        }
        assertThat(ExecutionBranch.findByHeaderValue(null)).isEmpty();
        assertThat(ExecutionBranch.findByHeaderValue("   ")).isEmpty();
        assertThat(ExecutionBranch.findByHeaderValue("UNKNOWN_BRANCH")).isEmpty();
        assertThatThrownBy(() -> ExecutionBranch.class.getDeclaredMethod("fromHeaderValue", String.class))
                .isInstanceOf(NoSuchMethodException.class);
    }
}
