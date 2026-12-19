package com.example.aotcache.store.domain;

import static java.util.Objects.requireNonNull;
import static java.util.function.Predicate.not;

import com.example.aotcache.contract.ProductStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.hibernate.annotations.Immutable;
import org.jspecify.annotations.Nullable;

/**
 * Read-only portable JPA entity representing a catalog product.
 *
 * <p>Annotated with Hibernate {@link Immutable} so persistence contexts skip dirty-checking snapshots,
 * and exposes zero setter or mutator methods.
 */
@Entity
@Immutable
@Table(
        name = "products",
        indexes = {
            @Index(name = "idx_products_sku", columnList = "sku", unique = true),
            @Index(name = "idx_products_category_status", columnList = "category, status"),
            @Index(name = "idx_products_featured_status", columnList = "featured, status")
        })
public class ProductEntity {

    @Id
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "sku", length = 64, nullable = false, unique = true, updatable = false)
    private String sku;

    @Column(name = "name", length = 200, nullable = false, updatable = false)
    private String name;

    @Column(name = "category", length = 64, nullable = false, updatable = false)
    private String category;

    @Column(name = "description", length = 1000, nullable = false, updatable = false)
    private String description;

    @Column(name = "unit_price", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal unitPrice;

    @Column(name = "weight_kg", precision = 8, scale = 3, nullable = false, updatable = false)
    private BigDecimal weightKg;

    @Column(name = "popularity_score", nullable = false, updatable = false)
    private int popularityScore;

    @Column(name = "featured", nullable = false, updatable = false)
    private boolean featured;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false, updatable = false)
    private ProductStatus status;

    @Column(name = "replacement_skus_csv", length = 512, updatable = false)
    private @Nullable String replacementSkusCsv;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @SuppressWarnings("NullAway.Init")
    protected ProductEntity() {
    }

    public ProductEntity(
            String id,
            String sku,
            String name,
            String category,
            String description,
            BigDecimal unitPrice,
            BigDecimal weightKg,
            int popularityScore,
            boolean featured,
            ProductStatus status,
            @Nullable List<String> replacementSkus,
            Instant createdAt) {
        this.id = requireNonNull(id, "id");
        this.sku = requireNonNull(sku, "sku");
        this.name = requireNonNull(name, "name");
        this.category = requireNonNull(category, "category");
        this.description = requireNonNull(description, "description");
        this.unitPrice = requireNonNull(unitPrice, "unitPrice");
        this.weightKg = requireNonNull(weightKg, "weightKg");
        this.popularityScore = popularityScore;
        this.featured = featured;
        this.status = requireNonNull(status, "status");
        this.replacementSkusCsv = encodeReplacementSkus(replacementSkus);
        this.createdAt = requireNonNull(createdAt, "createdAt");
    }

    private static @Nullable String encodeReplacementSkus(@Nullable List<String> replacementSkus) {
        if (replacementSkus == null || replacementSkus.isEmpty()) {
            return null;
        }
        return String.join(",", replacementSkus);
    }

    public String getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public String getCategory() {
        return category;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getWeightKg() {
        return weightKg;
    }

    public int getPopularityScore() {
        return popularityScore;
    }

    public boolean isFeatured() {
        return featured;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public @Nullable String getReplacementSkusCsv() {
        return replacementSkusCsv;
    }

    public List<String> getReplacementSkus() {
        if (replacementSkusCsv == null || replacementSkusCsv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(replacementSkusCsv.split(",", -1))
                .map(String::trim)
                .filter(not(String::isEmpty))
                .toList();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
