package com.manacommunity.api.food.controller;

import com.manacommunity.api.food.model.FoodOrder;
import com.manacommunity.api.food.security.FoodAccess;
import com.manacommunity.api.food.service.FoodDeliveryService;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/food/delivery")
@RequiredArgsConstructor
public class FoodDeliveryController {

    private final FoodDeliveryService deliveryService;
    private final FoodAccess foodAccess;

    @PostMapping("/{orderId}/dispatch")
    public ResponseEntity<FoodOrder> dispatchOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long orderId) {
        foodAccess.assertKitchenOf(principal, orderId);
        return ResponseEntity.ok(foodAccess.forViewer(principal, deliveryService.dispatchOrder(orderId)));
    }

    @PostMapping("/{orderId}/complete")
    public ResponseEntity<FoodOrder> completeDelivery(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long orderId,
            @RequestBody Map<String, String> body) {
        String otp = body != null ? body.get("otp") : null;
        foodAccess.assertKitchenOf(principal, orderId);
        return ResponseEntity.ok(foodAccess.forViewer(principal,
                deliveryService.verifyAndCompleteDelivery(orderId, otp)));
    }

    @GetMapping("/{orderId}/status")
    public ResponseEntity<FoodOrder> getDeliveryStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long orderId) {
        foodAccess.assertOrderParticipant(principal, orderId);
        return ResponseEntity.ok(foodAccess.forViewer(principal, deliveryService.getDeliveryStatus(orderId)));
    }
}