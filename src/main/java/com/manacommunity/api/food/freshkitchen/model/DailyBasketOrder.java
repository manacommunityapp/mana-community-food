package com.manacommunity.api.food.freshkitchen.model;

import com.manacommunity.common.model.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "daily_basket_orders")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false, exclude = "items")
@ToString(exclude = "items")
public class DailyBasketOrder extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_number", nullable = false, unique = true, length = 64)
    private String orderNumber;

    @Column(name = "channel", length = 32)
    @Builder.Default
    private String channel = "FOOD_DELIVERY";

    @Column(name = "buyer_id", nullable = false)
    private Long buyerId;

    @Column(name = "buyer_name", length = 120)
    private String buyerName;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "vendor_id", length = 64)
    @Builder.Default
    private String vendorId = "VND-FRESH-KITCHEN";

    @Column(name = "vendor_name", length = 120)
    @Builder.Default
    private String vendorName = "Mana Fresh Kitchen";

    @Column(name = "basket_id")
    private Long basketId;

    @Column(name = "channel_reference_id", length = 64)
    private String channelReferenceId;

    @Column(name = "status", nullable = false, length = 32)
    @Builder.Default
    private String status = "CONFIRMED"; // CONFIRMED, OUT_FOR_DELIVERY, DELIVERED, CANCELLED

    @Column(name = "subtotal_amount", precision = 10, scale = 2)
    private BigDecimal subtotalAmount;

    @Column(name = "total_amount", precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "savings_amount", precision = 10, scale = 2)
    private BigDecimal savingsAmount;

    @Column(name = "payment_method", length = 32)
    private String paymentMethod;

    @Column(name = "payment_status", length = 32)
    private String paymentStatus;

    @Column(name = "fulfillment_type", length = 32)
    @Builder.Default
    private String fulfillmentType = "DOORSTEP";

    @Column(name = "delivery_address", columnDefinition = "TEXT")
    private String deliveryAddress;

    @Column(name = "pickup_slot", length = 60)
    private String pickupSlot;

    @Column(name = "estimated_delivery_date")
    private LocalDate estimatedDeliveryDate;

    @Column(name = "actual_delivery_at")
    private LocalDateTime actualDeliveryAt;

    @Column(name = "handover_otp", length = 10)
    private String handoverOtp;

    @Column(name = "qr_token", length = 128)
    private String qrToken;

    @Column(name = "is_escrow_locked")
    @Builder.Default
    private Boolean isEscrowLocked = false;

    @Column(name = "vendor_notes", columnDefinition = "TEXT")
    private String vendorNotes;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<DailyBasketOrderItem> items = new ArrayList<>();
}