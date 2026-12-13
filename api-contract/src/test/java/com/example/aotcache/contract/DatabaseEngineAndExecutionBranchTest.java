package com.example.aotcache.contract;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatabaseEngineAndExecutionBranchTest {

    @Test
    void apiHeaderConstantsMatchSpecification() {
        assertThat(ApiHeaders.EXECUTION_BRANCH).isEqualTo("X-Execution-Branch");
        assertThat(ApiHeaders.IDEMPOTENCY_KEY).isEqualTo("Idempotency-Key");
    }

    @ParameterizedTest
    @ValueSource(strings = {"h2", "H2", " h2 ", "H2\n"})
    void parsesH2CaseInsensitively(String input) {
        assertThat(DatabaseEngine.fromString(input)).isEqualTo(DatabaseEngine.H2);
        assertThat(DatabaseEngine.H2.propertyValue()).isEqualTo("h2");
        assertThat(DatabaseEngine.H2.driverClassName()).isEqualTo("org.h2.Driver");
        assertThat(DatabaseEngine.H2.hibernateDialect()).isEqualTo("org.hibernate.dialect.H2Dialect");
        assertThat(DatabaseEngine.H2.defaultAotCacheFileName()).isEqualTo("store-app-h2.aot");
    }

    @ParameterizedTest
    @ValueSource(strings = {"sqlite", "SQLITE", "SqLiTe", " sqlite "})
    void parsesSqliteCaseInsensitively(String input) {
        assertThat(DatabaseEngine.fromString(input)).isEqualTo(DatabaseEngine.SQLITE);
        assertThat(DatabaseEngine.SQLITE.propertyValue()).isEqualTo("sqlite");
        assertThat(DatabaseEngine.SQLITE.driverClassName()).isEqualTo("org.sqlite.JDBC");
        assertThat(DatabaseEngine.SQLITE.hibernateDialect()).isEqualTo("org.hibernate.community.dialect.SQLiteDialect");
        assertThat(DatabaseEngine.SQLITE.defaultAotCacheFileName()).isEqualTo("store-app-sqlite.aot");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "postgres", "mysql"})
    void rejectsInvalidDatabaseEngineStrings(String invalid) {
        assertThatThrownBy(() -> DatabaseEngine.fromString(invalid))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void databaseEnginePropertyFallbackReturnsDefaultOnBlankOrNull() {
        assertThat(DatabaseEngine.fromPropertyOrDefault(null, DatabaseEngine.H2)).isEqualTo(DatabaseEngine.H2);
        assertThat(DatabaseEngine.fromPropertyOrDefault("   ", DatabaseEngine.SQLITE)).isEqualTo(DatabaseEngine.SQLITE);
        assertThat(DatabaseEngine.fromPropertyOrDefault("SQLITE", DatabaseEngine.H2)).isEqualTo(DatabaseEngine.SQLITE);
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
        assertThatThrownBy(() -> ExecutionBranch.fromHeaderValue("UNKNOWN_BRANCH"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
