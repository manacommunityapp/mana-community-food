package com.manacommunity.api.fresh.inventory.service;

import com.manacommunity.api.food.entity.ProductSubstitute;
import lombok.Getter;

import java.util.List;

@Getter
public class FreshOutOfStockException extends RuntimeException {
    private final String skuId;
    private final List<ProductSubstitute> substitutes;

    public FreshOutOfStockException(String skuId, List<ProductSubstitute> substitutes) {
        super("Sorry, just sold out: " + skuId);
        this.skuId = skuId;
        this.substitutes = substitutes != null ? substitutes : List.of();
    }
}
