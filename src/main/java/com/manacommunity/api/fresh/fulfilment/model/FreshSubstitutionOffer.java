package com.manacommunity.api.fresh.fulfilment.model;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.common.user.model.AppUser;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "fresh_substitution_offer", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshSubstitutionOffer {

    public enum OfferStatus { PENDING, ACCEPTED, CANCELLED, AUTO_SWAPPED, EXPIRED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "offer_ref", nullable = false, unique = true, length = 80)
    private String offerRef;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private CommerceOrder order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fulfilment_item_id")
    private FreshFulfilmentItem fulfilmentItem;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resident_user_id", nullable = false)
    private AppUser residentUser;

    @Column(name = "original_sku", nullable = false, length = 80)
    private String originalSku;

    @Column(name = "original_name", length = 200)
    private String originalName;

    @Column(name = "substitute_sku", nullable = false, length = 80)
    private String substituteSku;

    @Column(name = "substitute_name", length = 200)
    private String substituteName;

    @Column(name = "price_adjustment", nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal priceAdjustment = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private OfferStatus status = OfferStatus.PENDING;

    @Column(name = "notification_message", columnDefinition = "TEXT")
    private String notificationMessage;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
