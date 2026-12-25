package com.manacommunity.api.commerce.core.model;

public enum CommerceOrderStatus {
    PENDING,
    PAYMENT_AUTHORIZED,
    CONFIRMED,
    PROCESSING,
    PICKING,
    ALLOCATED,
    PICKED,
    PACKED,
    READY_FOR_PICKUP,
    OUT_FOR_DELIVERY,
    DELIVERED,
    PARTIAL,
    DELIVERY_FAILED,
    COMPLETED,
    CANCELLED,
    REFUNDED,
    DISPUTED
}