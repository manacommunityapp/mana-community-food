package com.manacommunity.api.food.grouporder.dto;

import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class JoinGroupOrderRequest {
    @Min(1)
    private int quantity = 1;
}
