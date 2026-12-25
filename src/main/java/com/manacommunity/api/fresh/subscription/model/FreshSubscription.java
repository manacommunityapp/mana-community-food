package com.manacommunity.api.fresh.subscription.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "fresh_subscription", indexes = {
        @Index(name = "idx_fsub_resident", columnList = "resident_id"),
        @Index(name = "idx_fsub_community", columnList = "community_id"),
        @Index(name = "idx_fsub_vendor", columnList = "vendor_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshSubscription {

    public enum Status { ACTIVE, PAUSED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "resident_id", nullable = false)
    private Long residentId;

    @Column(name = "vendor_id")
    private Long vendorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.ACTIVE;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "delivery_days_mask", nullable = false)
    @Builder.Default
    private Integer deliveryDaysMask = 0;

    @Column(name = "delivery_slot", length = 100)
    private String deliverySlot;

    @Column(name = "delivery_address", columnDefinition = "TEXT")
    private String deliveryAddress;

    @Column(name = "daily_total_amount", precision = 10, scale = 2)
    private BigDecimal dailyTotalAmount;

    @Column(name = "last_skipped_on")
    private LocalDate lastSkippedOn;

    @Column(name = "last_skip_reason", length = 40)
    private String lastSkipReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @OneToMany(mappedBy = "subscription", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<FreshSubscriptionItem> items = new ArrayList<>();

    @OneToMany(mappedBy = "subscription", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<FreshSubscriptionPause> pauses = new ArrayList<>();

    @PreUpdate
    void onUpdate() { this.updatedAt = Instant.now(); }
}
