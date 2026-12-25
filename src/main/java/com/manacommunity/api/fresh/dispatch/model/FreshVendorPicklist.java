package com.manacommunity.api.fresh.dispatch.model;

import com.manacommunity.api.vendor.entity.VmsVendor;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity(name = "FreshDispatchVendorPicklist")
@Table(
    name = "fresh_vendor_picklist",
    schema = "manacommunity",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_fresh_picklist_vendor_date", columnNames = {"vendor_id", "manifest_date"})
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshVendorPicklist {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "picklist_ref", nullable = false, unique = true, length = 80)
    private String picklistRef;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_id", nullable = false)
    private VmsVendor vendor;

    @Column(name = "manifest_date", nullable = false)
    private LocalDate manifestDate;

    @Column(name = "total_orders", nullable = false)
    @Builder.Default
    private Integer totalOrders = 0;

    @Column(name = "total_items", nullable = false)
    @Builder.Default
    private Integer totalItems = 0;

    @Column(name = "items_json", nullable = false, columnDefinition = "TEXT")
    private String itemsJson;

    @Column(name = "whatsapp_payload", columnDefinition = "TEXT")
    private String whatsappPayload;

    @Column(name = "whatsapp_sent_at")
    private Instant whatsappSentAt;

    @Column(name = "pdf_content", columnDefinition = "TEXT")
    private String pdfContent;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "GENERATED";

    @Column(name = "ops_editable_until")
    private Instant opsEditableUntil;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PreUpdate
    public void preUpdate() { this.updatedAt = Instant.now(); }
}
