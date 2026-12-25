package com.manacommunity.api.fresh.city.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ServiceabilityResolutionDto {
    private boolean isServiceable;
    private Long cityId;
    private String cityCode;
    private String cityName;
    private Long serviceZoneId;
    private String zoneCode;
    private String zoneName;
    private Long sectorId;
    private String sectorName;
    private String postalCode;
    private String operatingHours;
    private java.time.LocalTime cutoffTime;
    private List<String> allowedPaymentMethods;
    private java.math.BigDecimal minOrderAmount;
    private java.math.BigDecimal deliveryFee;
    private java.math.BigDecimal freeDeliveryAbove;
    private Integer estimatedDeliveryMinutes;
    private String message;
}
