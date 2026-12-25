package com.manacommunity.api.fresh.subscription.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "fresh_subscription_pause", indexes = {
        @Index(name = "idx_fsub_pause_sub", columnList = "subscription_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshSubscriptionPause {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subscription_id", nullable = false)
    private FreshSubscription subscription;

    @Column(name = "pause_from", nullable = false)
    private LocalDate pauseFrom;

    @Column(name = "pause_to", nullable = false)
    private LocalDate pauseTo;

    @Column(length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
