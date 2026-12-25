package com.manacommunity.api.fresh.inventory.model;

import com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.common.model.Community;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "fresh_replenishment_suggestion", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshReplenishmentSuggestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private Community community;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    private FreshFulfilmentLocation location;

    @Column(name = "sku_id", nullable = false, length = 80)
    private String skuId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_product_id")
    private VendorProduct vendorProduct;

    @Column(name = "trailing_7d_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal trailing7dQty = BigDecimal.ZERO;

    @Column(name = "reorder_point_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal reorderPointQty = BigDecimal.ZERO;

    @Column(name = "current_stock_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal currentStockQty = BigDecimal.ZERO;

    @Column(name = "suggested_order_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal suggestedOrderQty = BigDecimal.ZERO;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "OPEN";

    @Column(name = "calculated_for_date", nullable = false)
    private LocalDate calculatedForDate;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
