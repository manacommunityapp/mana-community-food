package com.manacommunity.api.food.controller;

import com.manacommunity.api.food.model.FoodRestaurant;
import com.manacommunity.api.food.model.MenuCategory;
import com.manacommunity.api.food.model.MenuItem;
import com.manacommunity.api.food.security.FoodAccess;
import com.manacommunity.api.food.service.FoodRestaurantService;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/food/restaurants")
@RequiredArgsConstructor
public class FoodRestaurantController {

    private final FoodRestaurantService restaurantService;
    private final FoodAccess foodAccess;

    @GetMapping
    public ResponseEntity<Page<FoodRestaurant>> getRestaurants(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Long communityId = TenantAccessGuard.ownCommunityId(principal);
        return ResponseEntity.ok(restaurantService.getRestaurants(page, size, communityId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<FoodRestaurant> getRestaurantById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        return ResponseEntity.ok(foodAccess.visibleRestaurant(principal, id));
    }

    @GetMapping({"/mine", "/my-restaurant"})
    public ResponseEntity<FoodRestaurant> getMyRestaurant(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(restaurantService.getMyRestaurant(principal.getId()));
    }

    @PostMapping
    public ResponseEntity<FoodRestaurant> createRestaurant(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody FoodRestaurant restaurant) {
        // A resident's kitchen stays hidden until a community admin approves it.
        restaurant.setCommunityId(TenantAccessGuard.ownCommunityId(principal));
        restaurant.setStatus(TenantAccessGuard.isManager(principal) ? "APPROVED" : "PENDING");
        return ResponseEntity.ok(restaurantService.createRestaurant(restaurant, principal.getId()));
    }

    @PutMapping("/{id}")
    public ResponseEntity<FoodRestaurant> updateRestaurant(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody FoodRestaurant restaurant) {
        foodAccess.managedRestaurant(principal, id);
        return ResponseEntity.ok(restaurantService.updateRestaurant(id, restaurant));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public ResponseEntity<FoodRestaurant> updateRestaurantStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        TenantAccessGuard.assertManagerOf(principal, restaurantService.getRestaurantById(id).getCommunityId());
        String status = body.get("status");
        return ResponseEntity.ok(restaurantService.updateRestaurantStatus(id, status));
    }

    @GetMapping("/featured")
    public ResponseEntity<List<FoodRestaurant>> getFeaturedRestaurants(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(restaurantService.getFeaturedRestaurants(TenantAccessGuard.ownCommunityId(principal)));
    }

    @GetMapping("/{restaurantId}/categories")
    public ResponseEntity<List<MenuCategory>> getCategories(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long restaurantId) {
        foodAccess.visibleRestaurant(principal, restaurantId);
        return ResponseEntity.ok(restaurantService.getCategories(restaurantId));
    }

    @PostMapping({"/{restaurantId}/categories", "/{restaurantId}/menu/categories"})
    public ResponseEntity<MenuCategory> createCategory(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long restaurantId,
            @RequestBody MenuCategory category) {
        foodAccess.managedRestaurant(principal, restaurantId);
        return ResponseEntity.ok(restaurantService.createCategory(restaurantId, category));
    }

    @GetMapping("/{restaurantId}/menu")
    public ResponseEntity<Page<MenuItem>> getMenuItems(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long restaurantId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Long categoryId) {
        foodAccess.visibleRestaurant(principal, restaurantId);
        return ResponseEntity.ok(restaurantService.getMenuItems(restaurantId, page, size, categoryId));
    }

    @PostMapping({"/{restaurantId}/menu", "/{restaurantId}/menu/items"})
    public ResponseEntity<MenuItem> createMenuItem(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long restaurantId,
            @RequestBody MenuItem item) {
        foodAccess.managedRestaurant(principal, restaurantId);
        return ResponseEntity.ok(restaurantService.createMenuItem(restaurantId, item));
    }

    @PatchMapping({"/{restaurantId}/menu/{itemId}/availability", "/{restaurantId}/menu/items/{itemId}/availability"})
    public ResponseEntity<MenuItem> toggleAvailability(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long restaurantId,
            @PathVariable Long itemId,
            @RequestParam(required = false) Boolean available) {
        foodAccess.managedRestaurant(principal, restaurantId);
        return ResponseEntity.ok(restaurantService.toggleMenuItemAvailability(restaurantId, itemId, available));
    }

    @GetMapping("/{restaurantId}/combos")
    public ResponseEntity<List<MenuItem>> getCombos(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long restaurantId) {
        foodAccess.visibleRestaurant(principal, restaurantId);
        return ResponseEntity.ok(restaurantService.getCombos(restaurantId));
    }
}

