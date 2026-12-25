package com.manacommunity.api.fresh.inventory.model;

import com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(
    name = "fresh_product_stock",
    schema = "manacommunity",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_fresh_product_stock_sku_loc", columnNames = {"sku_id", "location_id"})
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshProductStock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku_id", nullable = false, length = 80)
    private String skuId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_product_id")
    private VendorProduct vendorProduct;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id", nullable = false)
    private FreshFulfilmentLocation location;

    @Column(name = "available_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal availableQty = BigDecimal.ZERO;

    @Column(name = "reserved_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal reservedQty = BigDecimal.ZERO;

    @Column(name = "damaged_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal damagedQty = BigDecimal.ZERO;

    @Column(name = "expiry_at")
    private Instant expiryAt;

    @Version
    @Column(nullable = false)
    @Builder.Default
    private Long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = Instant.now(); }
}
