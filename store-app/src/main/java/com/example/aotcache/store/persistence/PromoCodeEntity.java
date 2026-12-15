package com.example.aotcache.store.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "promo_codes")
public class PromoCodeEntity {

    @Id
    @Column(name = "code", length = 48, nullable = false)
    private String code;

    @Column(name = "discount_percent", precision = 5, scale = 2, nullable = false)
    private BigDecimal discountPercent;

    @Column(name = "min_spend", precision = 12, scale = 2, nullable = false)
    private BigDecimal minSpend;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "expires_at_epoch_ms", nullable = false)
    private long expiresAtEpochMs;

    protected PromoCodeEntity() {
    }

    public PromoCodeEntity(
            String code,
            BigDecimal discountPercent,
            BigDecimal minSpend,
            boolean active,
            long expiresAtEpochMs
    ) {
        this.code = code;
        this.discountPercent = discountPercent;
        this.minSpend = minSpend;
        this.active = active;
        this.expiresAtEpochMs = expiresAtEpochMs;
    }

    public String getCode() {
        return code;
    }

    public BigDecimal getDiscountPercent() {
        return discountPercent;
    }

    public BigDecimal getMinSpend() {
        return minSpend;
    }

    public boolean isActive() {
        return active;
    }

    public long getExpiresAtEpochMs() {
        return expiresAtEpochMs;
    }

    public boolean isExpired(long nowEpochMs) {
        return !active || expiresAtEpochMs <= nowEpochMs;
    }
}
