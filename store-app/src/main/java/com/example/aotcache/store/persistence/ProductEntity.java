package com.example.aotcache.store.persistence;

import com.example.aotcache.store.contract.ProductCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

@Entity
@Table(
        name = "products",
        indexes = {
            @Index(name = "idx_products_category_price", columnList = "category, price"),
            @Index(name = "idx_products_featured_pop", columnList = "featured, popularity_score")
        }
)
public class ProductEntity {

    @Id
    @Column(name = "sku", length = 64, nullable = false)
    private String sku;

    @Column(name = "name", length = 180, nullable = false)
    private String name;

    @Column(name = "description", length = 512, nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 32, nullable = false)
    private ProductCategory category;

    @Column(name = "price", precision = 12, scale = 2, nullable = false)
    private BigDecimal price;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "featured", nullable = false)
    private boolean featured;

    @Column(name = "popularity_score", nullable = false)
    private int popularityScore;

    @Column(name = "replacement_skus", length = 256)
    private String replacementSkus;

    protected ProductEntity() {
    }

    public ProductEntity(
            String sku,
            String name,
            String description,
            ProductCategory category,
            BigDecimal price,
            boolean active,
            boolean featured,
            int popularityScore,
            String replacementSkus
    ) {
        this.sku = sku;
        this.name = name;
        this.description = description;
        this.category = category;
        this.price = price;
        this.active = active;
        this.featured = featured;
        this.popularityScore = popularityScore;
        this.replacementSkus = replacementSkus;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public ProductCategory getCategory() {
        return category;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isDiscontinued() {
        return !active;
    }

    public boolean isFeatured() {
        return featured;
    }

    public int getPopularityScore() {
        return popularityScore;
    }

    public String getReplacementSkus() {
        return replacementSkus;
    }

    public List<String> getReplacementSkuList() {
        if (replacementSkus == null || replacementSkus.isBlank()) {
            return List.of();
        }
        return Arrays.stream(replacementSkus.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
