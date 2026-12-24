package com.manacommunity.api.food.controller;

import com.manacommunity.api.food.model.FoodSubscription;
import com.manacommunity.api.food.model.SubscriptionPlan;
import com.manacommunity.api.food.security.FoodAccess;
import com.manacommunity.api.food.service.FoodSubscriptionService;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/food/subscriptions")
@RequiredArgsConstructor
public class FoodSubscriptionController {

    private final FoodSubscriptionService subscriptionService;
    private final FoodAccess foodAccess;

    @GetMapping("/plans")
    public ResponseEntity<List<SubscriptionPlan>> getPlans(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long restaurantId) {
        if (restaurantId == null) {
            return ResponseEntity.ok(subscriptionService.getCommunityPlans(TenantAccessGuard.ownCommunityId(principal)));
        }
        foodAccess.visibleRestaurant(principal, restaurantId);
        return ResponseEntity.ok(subscriptionService.getPlans(restaurantId));
    }

    @GetMapping("/plans/{id}")
    public ResponseEntity<SubscriptionPlan> getPlanById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        SubscriptionPlan plan = subscriptionService.getPlanById(id);
        foodAccess.visibleRestaurant(principal, plan.getRestaurantId());
        return ResponseEntity.ok(plan);
    }

    @PostMapping("/plans")
    public ResponseEntity<SubscriptionPlan> createPlan(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody SubscriptionPlan plan) {
        foodAccess.managedRestaurant(principal, plan.getRestaurantId());
        return ResponseEntity.ok(subscriptionService.createPlan(plan));
    }

    @PostMapping
    public ResponseEntity<FoodSubscription> subscribe(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Long> body) {
        Long planId = body.get("planId");
        if (planId == null) {
            throw new IllegalArgumentException("planId is required");
        }
        foodAccess.visibleRestaurant(principal, subscriptionService.getPlanById(planId).getRestaurantId());
        return ResponseEntity.ok(subscriptionService.subscribe(principal.getId(), planId));
    }

    @GetMapping("/mine")
    public ResponseEntity<List<FoodSubscription>> getMySubscriptions(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(subscriptionService.getMySubscriptions(principal.getId()));
    }

    @PatchMapping("/{id}/pause")
    public ResponseEntity<FoodSubscription> pauseSubscription(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        return ResponseEntity.ok(subscriptionService.updateSubscriptionStatus(principal.getId(), id, "PAUSED"));
    }

    @PatchMapping("/{id}/resume")
    public ResponseEntity<FoodSubscription> resumeSubscription(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        return ResponseEntity.ok(subscriptionService.updateSubscriptionStatus(principal.getId(), id, "ACTIVE"));
    }

    @PatchMapping("/{id}/cancel")
    public ResponseEntity<FoodSubscription> cancelSubscription(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        return ResponseEntity.ok(subscriptionService.updateSubscriptionStatus(principal.getId(), id, "CANCELLED"));
    }
}

