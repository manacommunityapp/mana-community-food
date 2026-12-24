package com.manacommunity.api.food.controller;

import com.manacommunity.api.food.model.GroceryItem;
import com.manacommunity.api.food.model.GroceryOrder;
import com.manacommunity.api.food.service.GroceryService;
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
@RequestMapping("/api/food/grocery")
@RequiredArgsConstructor
public class GroceryController {

    private final GroceryService groceryService;

    @GetMapping("/items")
    public ResponseEntity<Page<GroceryItem>> getItems(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(groceryService.getItems(TenantAccessGuard.ownCommunityId(principal), category, page, size));
    }

    @GetMapping("/items/{id}")
    public ResponseEntity<GroceryItem> getItemById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        GroceryItem item = groceryService.getItemById(id);
        TenantAccessGuard.assertSameCommunity(principal, item.getCommunityId());
        return ResponseEntity.ok(item);
    }

    @GetMapping("/items/organic")
    public ResponseEntity<List<GroceryItem>> getOrganicItems(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(groceryService.getOrganicItems(TenantAccessGuard.ownCommunityId(principal)));
    }

    @PostMapping("/items")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public ResponseEntity<GroceryItem> createItem(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GroceryItem item) {
        item.setCommunityId(TenantAccessGuard.resolveCommunityId(principal, item.getCommunityId()));
        return ResponseEntity.ok(groceryService.createItem(item));
    }

    @PutMapping("/items/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public ResponseEntity<GroceryItem> updateItem(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody GroceryItem item) {
        TenantAccessGuard.assertManagerOf(principal, groceryService.getItemById(id).getCommunityId());
        return ResponseEntity.ok(groceryService.updateItem(id, item));
    }

    @GetMapping("/orders")
    public ResponseEntity<Page<GroceryOrder>> getMyOrders(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(groceryService.getUserOrders(principal.getId(), page, size));
    }

    @GetMapping("/orders/{id}")
    public ResponseEntity<GroceryOrder> getOrderById(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        GroceryOrder order = groceryService.getOrderById(id);
        if (!TenantAccessGuard.userId(principal).equals(order.getUserId())) {
            TenantAccessGuard.assertManagerOf(principal, order.getCommunityId());
        }
        return ResponseEntity.ok(order);
    }

    @PostMapping("/orders")
    public ResponseEntity<GroceryOrder> placeOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GroceryOrder order) {
        return ResponseEntity.ok(groceryService.placeOrder(
                principal.getId(), TenantAccessGuard.ownCommunityId(principal), order));
    }

    @PatchMapping("/orders/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public ResponseEntity<GroceryOrder> updateOrderStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        TenantAccessGuard.assertManagerOf(principal, groceryService.getOrderById(id).getCommunityId());
        return ResponseEntity.ok(groceryService.updateOrderStatus(id, body.get("status")));
    }
}
