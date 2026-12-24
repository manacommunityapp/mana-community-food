package com.manacommunity.api.food.freshkitchen.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "daily_basket_order_items")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DailyBasketOrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    @JsonIgnore
    @ToString.Exclude
    private DailyBasketOrder order;

    @Column(name = "product_id", nullable = false, length = 64)
    private String productId;

    @Column(name = "sku", length = 64)
    private String sku;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "total_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalPrice;
}