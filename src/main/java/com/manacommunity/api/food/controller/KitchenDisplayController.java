package com.manacommunity.api.food.controller;

import com.manacommunity.api.food.model.FoodOrder;
import com.manacommunity.api.food.security.FoodAccess;
import com.manacommunity.api.food.service.KitchenDisplayService;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/food/kds")
@RequiredArgsConstructor
public class KitchenDisplayController {

    private final KitchenDisplayService kdsService;
    private final FoodAccess foodAccess;

    @GetMapping("/orders")
    public ResponseEntity<List<FoodOrder>> getLiveKitchenOrders(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam Long restaurantId,
            @RequestParam(required = false) String status) {
        foodAccess.managedRestaurant(principal, restaurantId);
        return ResponseEntity.ok(kdsService.getLiveKitchenOrders(restaurantId, status).stream()
                .map(order -> foodAccess.forViewer(principal, order))
                .toList());
    }

    @PostMapping("/orders/{id}/accept")
    public ResponseEntity<FoodOrder> acceptOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam(required = false, defaultValue = "25") Integer prepMinutes) {
        foodAccess.assertKitchenOf(principal, id);
        return ResponseEntity.ok(foodAccess.forViewer(principal, kdsService.acceptOrder(id, prepMinutes)));
    }

    @PostMapping("/orders/{id}/ready")
    public ResponseEntity<FoodOrder> markOrderReady(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        foodAccess.assertKitchenOf(principal, id);
        return ResponseEntity.ok(foodAccess.forViewer(principal, kdsService.markOrderReady(id)));
    }

    @PostMapping("/orders/{id}/reject")
    public ResponseEntity<FoodOrder> rejectOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : "KITCHEN_REJECTED";
        foodAccess.assertKitchenOf(principal, id);
        return ResponseEntity.ok(foodAccess.forViewer(principal, kdsService.rejectOrder(id, reason)));
    }
}