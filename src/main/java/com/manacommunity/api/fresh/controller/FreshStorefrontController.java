package com.manacommunity.api.fresh.controller;

import com.manacommunity.api.fresh.catalog.model.FreshCategory;
import com.manacommunity.api.fresh.fulfilment.service.FreshOrderRouterService;
import com.manacommunity.api.fresh.inventory.service.FreshOutOfStockException;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/fresh/storefront")
@RequiredArgsConstructor
public class FreshStorefrontController {

    private final FreshOrderRouterService orderRouterService;
    private final AppUserRepository userRepository;

    @GetMapping("/catalog")
    public ResponseEntity<List<Map<String, Object>>> getUnifiedCatalog(
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) FreshCategory category,
            @RequestParam(required = false) String search,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long cid = communityId != null ? communityId : (principal != null && principal.getCommunityId() != null ? principal.getCommunityId() : 1L);
        return ResponseEntity.ok(orderRouterService.getUnifiedCatalog(cid, category, search));
    }

    public record CheckoutRequest(Long communityId, List<FreshOrderRouterService.RoutedCartItem> items,
                                  String deliveryAddress, String deliverySlot, String paymentMethod) {}

    @PostMapping("/checkout")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> checkout(
            @RequestBody CheckoutRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser buyer = userRepository.findById(principal.getId())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        Long cid = req.communityId() != null ? req.communityId()
                : (buyer.getCommunity() != null ? buyer.getCommunity().getId() : 1L);
        try {
            return ResponseEntity.ok(orderRouterService.routeAndCheckout(
                    buyer, cid, req.items(), req.deliveryAddress(), req.deliverySlot(), req.paymentMethod()));
        } catch (FreshOutOfStockException oos) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "message", oos.getMessage(),
                    "skuId", oos.getSkuId(),
                    "substitutes", oos.getSubstitutes()
            ));
        }
    }

    @GetMapping("/orders")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<Map<String, Object>>> getMyOrders(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(orderRouterService.getMyFreshOrders(principal.getId()));
    }

    @GetMapping("/orders/{orderId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> getOrderDetail(
            @PathVariable Long orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(orderRouterService.getFreshOrderDetail(orderId, principal.getId(), isAdmin(principal)));
    }

    @PostMapping("/orders/{orderId}/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> cancelOrder(
            @PathVariable Long orderId,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        String reason = body != null ? body.get("reason") : null;
        return ResponseEntity.ok(orderRouterService.cancelFreshOrder(orderId, principal.getId(), isAdmin(principal), reason));
    }

    private boolean isAdmin(UserPrincipal principal) {
        if (principal == null || principal.getAuthorities() == null) return false;
        return principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }
}
