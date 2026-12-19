package com.example.aotcache.store.domain;

import static java.util.Objects.requireNonNull;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.Immutable;
import org.jspecify.annotations.Nullable;

/**
 * Read-only portable JPA entity representing a promotional discount code.
 *
 * <p>Annotated with Hibernate {@link Immutable} with zero setter or mutator methods so promo lookup
 * queries incur no dirty-checking overhead.
 */
@Entity
@Immutable
@Table(
        name = "promo_codes",
        indexes = {
            @Index(name = "idx_promo_codes_code", columnList = "code", unique = true)
        })
public class PromoCodeEntity {

    @Id
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "code", length = 64, nullable = false, unique = true, updatable = false)
    private String code;

    @Column(name = "description", length = 255, nullable = false, updatable = false)
    private String description;

    @Column(name = "discount_percent", precision = 5, scale = 2, nullable = false, updatable = false)
    private BigDecimal discountPercent;

    @Column(name = "flat_discount_amount", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal flatDiscountAmount;

    @Column(name = "minimum_spend", precision = 12, scale = 2, nullable = false, updatable = false)
    private BigDecimal minimumSpend;

    @Column(name = "active", nullable = false, updatable = false)
    private boolean active;

    @Column(name = "starts_at", nullable = false, updatable = false)
    private Instant startsAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "max_uses", updatable = false)
    private @Nullable Integer maxUses;

    @Column(name = "current_uses", nullable = false, updatable = false)
    private int currentUses;

    @SuppressWarnings("NullAway.Init")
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
            @Nullable Integer maxUses,
            int currentUses) {
        if (currentUses < 0) {
            throw new IllegalArgumentException("currentUses must be >= 0");
        }
        this.id = requireNonNull(id, "id");
        this.code = requireNonNull(code, "code");
        this.description = requireNonNull(description, "description");
        this.discountPercent = requireNonNull(discountPercent, "discountPercent");
        this.flatDiscountAmount = requireNonNull(flatDiscountAmount, "flatDiscountAmount");
        this.minimumSpend = requireNonNull(minimumSpend, "minimumSpend");
        this.active = active;
        this.startsAt = requireNonNull(startsAt, "startsAt");
        this.expiresAt = requireNonNull(expiresAt, "expiresAt");
        this.maxUses = maxUses;
        this.currentUses = currentUses;
    }

    public String getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getDiscountPercent() {
        return discountPercent;
    }

    public BigDecimal getFlatDiscountAmount() {
        return flatDiscountAmount;
    }

    public BigDecimal getMinimumSpend() {
        return minimumSpend;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public @Nullable Integer getMaxUses() {
        return maxUses;
    }

    public int getCurrentUses() {
        return currentUses;
    }

    public boolean isValidAt(Instant instant, BigDecimal subtotal) {
        requireNonNull(instant, "instant");
        requireNonNull(subtotal, "subtotal");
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
