package com.manacommunity.api.fresh.vendor.model;

import com.manacommunity.api.fresh.city.model.FreshServiceZone;
import com.manacommunity.api.vendor.entity.VmsVendor;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
    name = "fresh_vendor_service_zone",
    schema = "manacommunity",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_fresh_vendor_service_zone", columnNames = {"vms_vendor_id", "service_zone_id"})
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshVendorServiceZone {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vms_vendor_id", nullable = false)
    private VmsVendor vendor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_zone_id", nullable = false)
    private FreshServiceZone serviceZone;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
