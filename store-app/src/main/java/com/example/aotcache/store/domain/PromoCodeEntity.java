package com.example.aotcache.store.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(
        name = "promo_codes",
        indexes = {
            @Index(name = "idx_promo_codes_code", columnList = "code", unique = true)
        })
public class PromoCodeEntity {

    @Id
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "code", length = 64, nullable = false, unique = true)
    private String code;

    @Column(name = "description", length = 255, nullable = false)
    private String description;

    @Column(name = "discount_percent", precision = 5, scale = 2, nullable = false)
    private BigDecimal discountPercent;

    @Column(name = "flat_discount_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal flatDiscountAmount;

    @Column(name = "minimum_spend", precision = 12, scale = 2, nullable = false)
    private BigDecimal minimumSpend;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "max_uses")
    private Integer maxUses;

    @Column(name = "current_uses", nullable = false)
    private int currentUses;

    protected PromoCodeEntity() {
    }

    public PromoCodeEntity(
            String id,
            String code,
            String description,
            BigDecimal discountPercent,
            BigDecimal flatDiscountAmount,
            BigDecimal minimumSpend,
            boolean active,
            Instant startsAt,
            Instant expiresAt,
            Integer maxUses,
            int currentUses) {
        this.id = Objects.requireNonNull(id, "id");
        this.code = Objects.requireNonNull(code, "code");
        this.description = Objects.requireNonNull(description, "description");
        this.discountPercent = Objects.requireNonNull(discountPercent, "discountPercent");
        this.flatDiscountAmount = Objects.requireNonNull(flatDiscountAmount, "flatDiscountAmount");
        this.minimumSpend = Objects.requireNonNull(minimumSpend, "minimumSpend");
        this.active = active;
        this.startsAt = Objects.requireNonNull(startsAt, "startsAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        this.maxUses = maxUses;
        this.currentUses = currentUses;
    }

    public String getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getDiscountPercent() {
        return discountPercent;
    }

    public void setDiscountPercent(BigDecimal discountPercent) {
        this.discountPercent = discountPercent;
    }

    public BigDecimal getFlatDiscountAmount() {
        return flatDiscountAmount;
    }

    public void setFlatDiscountAmount(BigDecimal flatDiscountAmount) {
        this.flatDiscountAmount = flatDiscountAmount;
    }

    public BigDecimal getMinimumSpend() {
        return minimumSpend;
    }

    public void setMinimumSpend(BigDecimal minimumSpend) {
        this.minimumSpend = minimumSpend;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(Instant startsAt) {
        this.startsAt = startsAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Integer getMaxUses() {
        return maxUses;
    }

    public void setMaxUses(Integer maxUses) {
        this.maxUses = maxUses;
    }

    public int getCurrentUses() {
        return currentUses;
    }

    public void setCurrentUses(int currentUses) {
        this.currentUses = currentUses;
    }

    public boolean isValidAt(Instant instant, BigDecimal subtotal) {
        if (!active) {
            return false;
        }
        if (instant.isBefore(startsAt) || instant.isAfter(expiresAt)) {
            return false;
        }
        if (maxUses != null && currentUses >= maxUses) {
            return false;
        }
        return subtotal.compareTo(minimumSpend) >= 0;
    }
}
