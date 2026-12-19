package com.example.aotcache.store.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.contract.ProductStatus;
import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.domain.ProductEntity;
import com.example.aotcache.store.repository.ProductCatalogProjection;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class CatalogMapperTest {

    private static final Instant CREATED_AT = Instant.parse("2026-01-15T12:00:00Z");

    @Test
    void catalogMapperIsZeroInstanceUtilityEnum() {
        assertThat(CatalogMapper.values()).isEmpty();
    }

    @Test
    void translatesEveryProductStatusRoundTripBetweenPersistenceAndWireContract() {
        for (var domainStatus : com.example.aotcache.store.domain.ProductStatus.values()) {
            var wireStatus = CatalogMapper.toWireStatus(domainStatus);
            assertThat(wireStatus.name()).isEqualTo(domainStatus.name());
            assertThat(CatalogMapper.toDomainStatus(wireStatus)).isEqualTo(domainStatus);
        }

        for (var wireStatus : ProductStatus.values()) {
            var domainStatus = CatalogMapper.toDomainStatus(wireStatus);
            assertThat(domainStatus.name()).isEqualTo(wireStatus.name());
            assertThat(CatalogMapper.toWireStatus(domainStatus)).isEqualTo(wireStatus);
        }
    }

    @Test
    void mapsProductCatalogProjectionToProductSummaryResponse() {
        var projection = new ProductCatalogProjection(
                "SKU-HOT-001",
                "Wireless Headphones",
                "ELECTRONICS",
                new BigDecimal("149.99"),
                com.example.aotcache.store.domain.ProductStatus.ACTIVE,
                true,
                980,
                42);

        var summary = CatalogMapper.toSummaryResponse(projection);

        assertThat(summary.sku()).isEqualTo("SKU-HOT-001");
        assertThat(summary.name()).isEqualTo("Wireless Headphones");
        assertThat(summary.category()).isEqualTo("ELECTRONICS");
        assertThat(summary.unitPrice()).isEqualByComparingTo("149.99");
        assertThat(summary.status()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(summary.featured()).isTrue();
        assertThat(summary.popularityScore()).isEqualTo(980);
        assertThat(summary.availableStock()).isEqualTo(42);
    }

    @Test
    void mapsProductEntityAndMissingInventoryToDetailResponseWithZeroStockAndLowStockFlag() {
        var product = new ProductEntity(
                "prod-1",
                "SKU-DISC-001",
                "Legacy Dock",
                "HOME_OFFICE",
                "Legacy USB-C dock",
                new BigDecimal("89.99"),
                new BigDecimal("0.450"),
                310,
                false,
                com.example.aotcache.store.domain.ProductStatus.DISCONTINUED,
                List.of("SKU-HOT-001"),
                CREATED_AT);

        var detail = CatalogMapper.toDetailResponse(product, (InventoryItemEntity) null, product.getReplacementSkus());

        assertThat(detail.sku()).isEqualTo("SKU-DISC-001");
        assertThat(detail.status()).isEqualTo(ProductStatus.DISCONTINUED);
        assertThat(detail.availableStock()).isZero();
        assertThat(detail.lowStock()).isTrue();
        assertThat(detail.replacementSkus()).containsExactly("SKU-HOT-001");
    }
}
