package com.example.aotcache.store.domain;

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
import java.util.Objects;

@Entity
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

    @Column(name = "sku", length = 64, nullable = false, unique = true)
    private String sku;

    @Column(name = "name", length = 200, nullable = false)
    private String name;

    @Column(name = "category", length = 64, nullable = false)
    private String category;

    @Column(name = "description", length = 1000, nullable = false)
    private String description;

    @Column(name = "unit_price", precision = 12, scale = 2, nullable = false)
    private BigDecimal unitPrice;

    @Column(name = "weight_kg", precision = 8, scale = 3, nullable = false)
    private BigDecimal weightKg;

    @Column(name = "popularity_score", nullable = false)
    private int popularityScore;

    @Column(name = "featured", nullable = false)
    private boolean featured;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private ProductStatus status;

    @Column(name = "replacement_skus_csv", length = 512)
    private String replacementSkusCsv;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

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
            List<String> replacementSkus,
            Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.sku = Objects.requireNonNull(sku, "sku");
        this.name = Objects.requireNonNull(name, "name");
        this.category = Objects.requireNonNull(category, "category");
        this.description = Objects.requireNonNull(description, "description");
        this.unitPrice = Objects.requireNonNull(unitPrice, "unitPrice");
        this.weightKg = Objects.requireNonNull(weightKg, "weightKg");
        this.popularityScore = popularityScore;
        this.featured = featured;
        this.status = Objects.requireNonNull(status, "status");
        setReplacementSkus(replacementSkus);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public String getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }

    public BigDecimal getWeightKg() {
        return weightKg;
    }

    public void setWeightKg(BigDecimal weightKg) {
        this.weightKg = weightKg;
    }

    public int getPopularityScore() {
        return popularityScore;
    }

    public void setPopularityScore(int popularityScore) {
        this.popularityScore = popularityScore;
    }

    public boolean isFeatured() {
        return featured;
    }

    public void setFeatured(boolean featured) {
        this.featured = featured;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public void setStatus(ProductStatus status) {
        this.status = status;
    }

    public String getReplacementSkusCsv() {
        return replacementSkusCsv;
    }

    public List<String> getReplacementSkus() {
        if (replacementSkusCsv == null || replacementSkusCsv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(replacementSkusCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public final void setReplacementSkus(List<String> replacementSkus) {
        if (replacementSkus == null || replacementSkus.isEmpty()) {
            this.replacementSkusCsv = null;
        } else {
            this.replacementSkusCsv = String.join(",", replacementSkus);
        }
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
