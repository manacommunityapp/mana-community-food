package com.manacommunity.api.food.controller;

import com.manacommunity.api.food.model.FoodCart;
import com.manacommunity.api.food.model.MenuItem;
import com.manacommunity.api.food.security.FoodAccess;
import com.manacommunity.api.food.service.FoodCartService;
import com.manacommunity.common.exception.UnauthorizedActionException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/food/cart")
@RequiredArgsConstructor
public class FoodCartController {

    private final FoodCartService cartService;
    private final FoodAccess foodAccess;

    @GetMapping
    public ResponseEntity<FoodCart> getCart(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Long userId) {
        return ResponseEntity.ok(cartService.getOrCreateCart(community(principal, communityId), self(principal, userId)));
    }

    @PostMapping("/items")
    public ResponseEntity<FoodCart> addItem(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Long userId,
            @RequestBody Map<String, Object> req) {
        Long restaurantId = requiredId(req, "restaurantId");
        Long menuItemId = requiredId(req, "menuItemId");
        int quantity = req.containsKey("quantity") ? Integer.parseInt(req.get("quantity").toString()) : 1;
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1");
        }
        MenuItem menuItem = foodAccess.orderableMenuItem(principal, restaurantId, menuItemId);
        String notes = req.containsKey("notes") ? (String) req.get("notes") : null;

        return ResponseEntity.ok(cartService.addItem(
                community(principal, communityId), self(principal, userId), restaurantId, menuItemId,
                menuItem.getName(), menuItem.getPrice(), quantity, notes));
    }

    @DeleteMapping("/items/{itemId}")
    public ResponseEntity<FoodCart> removeItem(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Long userId,
            @PathVariable Long itemId) {
        return ResponseEntity.ok(cartService.removeItem(community(principal, communityId), self(principal, userId), itemId));
    }

    @DeleteMapping
    public ResponseEntity<FoodCart> clearCart(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Long userId) {
        return ResponseEntity.ok(cartService.clearCart(community(principal, communityId), self(principal, userId)));
    }

    /** Older clients still send communityId and userId; they may only name the caller's own. */
    private static Long community(UserPrincipal principal, Long requested) {
        return TenantAccessGuard.resolveCommunityId(principal, requested);
    }

    private static Long self(UserPrincipal principal, Long requested) {
        Long own = TenantAccessGuard.userId(principal);
        if (requested != null && !own.equals(requested)) {
            throw new UnauthorizedActionException("Access denied: you can only use your own cart");
        }
        return own;
    }

    private static Long requiredId(Map<String, Object> req, String field) {
        Object value = req.get(field);
        if (value == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        return Long.valueOf(value.toString());
    }
}
