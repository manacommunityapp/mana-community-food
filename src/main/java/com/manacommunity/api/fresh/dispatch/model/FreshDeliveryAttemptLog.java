package com.manacommunity.api.fresh.dispatch.model;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "fresh_delivery_attempt_log", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshDeliveryAttemptLog {

    public enum AttemptStatus { IN_PROGRESS, DELIVERED, DELIVERY_FAILED, RETRY_SCHEDULED, REFUNDED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private CommerceOrder order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fulfilment_group_id")
    private FreshFulfilmentGroup fulfilmentGroup;

    @Column(name = "is_perishable", nullable = false)
    @Builder.Default
    private Boolean isPerishable = false;

    @Column(name = "call_attempts", nullable = false)
    @Builder.Default
    private Integer callAttempts = 0;

    @Column(name = "door_wait_minutes", nullable = false)
    @Builder.Default
    private Integer doorWaitMinutes = 0;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    @Builder.Default
    private AttemptStatus status = AttemptStatus.IN_PROGRESS;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "failed_at")
    private Instant failedAt;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "auto_refund_triggered", nullable = false)
    @Builder.Default
    private Boolean autoRefundTriggered = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = Instant.now(); }
}
