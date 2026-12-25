package com.manacommunity.api.fresh.dispatch.model;

import com.manacommunity.common.model.Community;
import com.manacommunity.common.user.model.AppUser;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity(name = "FreshDispatchDeliveryRoute")
@Table(name = "fresh_delivery_route", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshDeliveryRoute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "route_ref", nullable = false, unique = true, length = 80)
    private String routeRef;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private Community community;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "runner_user_id")
    private AppUser runnerUser;

    @Column(name = "runner_name", length = 120)
    private String runnerName;

    @Column(name = "manifest_date", nullable = false)
    private LocalDate manifestDate;

    @Column(name = "slot_label", length = 80)
    private String slotLabel;

    @Column(name = "total_stops", nullable = false)
    @Builder.Default
    private Integer totalStops = 0;

    @Column(name = "cod_cash_to_collect", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal codCashToCollect = BigDecimal.ZERO;

    @Column(name = "route_stops_json", nullable = false, columnDefinition = "TEXT")
    private String routeStopsJson;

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
