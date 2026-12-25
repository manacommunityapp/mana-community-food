package com.manacommunity.api.fresh.inventory.controller;

import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.model.FreshReplenishmentSuggestion;
import com.manacommunity.api.fresh.inventory.model.FreshStockTransfer;
import com.manacommunity.api.fresh.inventory.service.FreshOutOfStockException;
import com.manacommunity.api.fresh.inventory.service.FreshProductStockService;
import com.manacommunity.api.fresh.security.FreshSecurityEvaluator;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.common.user.repository.AppUserRepository;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/v1/fresh/warehouse-stock")
@RequiredArgsConstructor
public class FreshWarehouseStockController {

    private final FreshProductStockService stockService;
    private final AppUserRepository userRepository;
    private final VendorProductRepository vendorProductRepository;
    private final FreshSecurityEvaluator freshSecurity;

    @GetMapping("/sku/{skuId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    @Transactional(readOnly = true)
    public ResponseEntity<List<FreshProductStock>> getStock(
            @PathVariable String skuId,
            @AuthenticationPrincipal UserPrincipal principal) {
        List<FreshProductStock> all = stockService.getStockForSku(skuId);
        if (isPlatformAdmin(principal)) {
            return ResponseEntity.ok(all);
        }
        return ResponseEntity.ok(all.stream()
                .filter(s -> canAccessVendorProduct(principal, s.getVendorProduct()))
                .toList());
    }

    @GetMapping("/location/{locationId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    @Transactional(readOnly = true)
    public ResponseEntity<List<FreshProductStock>> getStockByLocation(
            @PathVariable Long locationId,
            @AuthenticationPrincipal UserPrincipal principal) {
        List<FreshProductStock> all = stockService.getStockByLocation(locationId);
        if (isPlatformAdmin(principal)) {
            return ResponseEntity.ok(all);
        }
        return ResponseEntity.ok(all.stream()
                .filter(s -> canAccessVendorProduct(principal, s.getVendorProduct()))
                .toList());
    }

    @PostMapping("/upsert")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    @Transactional
    public ResponseEntity<FreshProductStock> upsertStock(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        String skuId = (String) body.get("skuId");
        Long vendorProductId = body.get("vendorProductId") != null ? Long.valueOf(body.get("vendorProductId").toString()) : null;
        Long locationId = Long.valueOf(body.get("locationId").toString());

        if (!isPlatformAdmin(principal)) {
            if (vendorProductId == null) {
                throw new AccessDeniedException("Only platform administrators can manage 1P warehouse stock");
            }
            VendorProduct vp = vendorProductRepository.findById(vendorProductId)
                    .orElseThrow(() -> new IllegalArgumentException("Vendor product not found: " + vendorProductId));
            if (!canAccessVendorProduct(principal, vp)) {
                throw new AccessDeniedException("Warehouse stock belongs to another vendor or community");
            }
            for (FreshProductStock existing : stockService.getStockForSku(skuId)) {
                if (existing.getLocation() != null && Objects.equals(existing.getLocation().getId(), locationId)
                        && !canAccessVendorProduct(principal, existing.getVendorProduct())) {
                    throw new AccessDeniedException("Warehouse stock belongs to another vendor or community");
                }
            }
        }

        return ResponseEntity.ok(stockService.upsertStock(
                skuId,
                vendorProductId,
                locationId,
                body.get("availableQty") != null ? new BigDecimal(body.get("availableQty").toString()) : BigDecimal.ZERO,
                body.get("damagedQty") != null ? new BigDecimal(body.get("damagedQty").toString()) : null,
                body.get("expiryAt") != null ? Instant.parse(body.get("expiryAt").toString()) : null
        ));
    }

    @PostMapping("/reserve")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> reserve(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required");
        }
        try {
            var user = userRepository.findById(principal.getId()).orElseThrow();
            var res = stockService.reserveStock(
                    user,
                    (String) body.get("skuId"),
                    Long.valueOf(body.get("locationId").toString()),
                    new BigDecimal(body.get("quantity").toString()),
                    body.get("orderId") != null ? Long.valueOf(body.get("orderId").toString()) : null
            );
            return ResponseEntity.ok(Map.of(
                    "reservationToken", res.getReservationToken(),
                    "expiresAt", res.getExpiresAt().toString(),
                    "status", res.getStatus().name()
            ));
        } catch (FreshOutOfStockException oos) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "message", oos.getMessage(),
                    "skuId", oos.getSkuId(),
                    "substitutes", oos.getSubstitutes()
            ));
        }
    }

    @PostMapping("/transfers")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    @Transactional
    public ResponseEntity<FreshStockTransfer> transfer(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        String skuId = (String) body.get("skuId");
        Long sourceLocationId = Long.valueOf(body.get("sourceLocationId").toString());
        Long destLocationId = Long.valueOf(body.get("destinationLocationId").toString());
        if (!isPlatformAdmin(principal)) {
            boolean ownsSource = stockService.getStockForSku(skuId).stream()
                    .filter(s -> s.getLocation() != null && Objects.equals(s.getLocation().getId(), sourceLocationId))
                    .anyMatch(s -> canAccessVendorProduct(principal, s.getVendorProduct()));
            if (!ownsSource) {
                throw new AccessDeniedException("Source warehouse stock belongs to another vendor or community");
            }
        }
        return ResponseEntity.ok(stockService.transferStock(
                skuId,
                sourceLocationId,
                destLocationId,
                new BigDecimal(body.get("quantity").toString()),
                principal != null ? principal.getId() : null,
                (String) body.get("notes")
        ));
    }

    @GetMapping("/transfers")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    @Transactional(readOnly = true)
    public ResponseEntity<List<FreshStockTransfer>> getTransfers(
            @AuthenticationPrincipal UserPrincipal principal) {
        List<FreshStockTransfer> all = stockService.getAllTransfers();
        if (isPlatformAdmin(principal)) {
            return ResponseEntity.ok(all);
        }
        return ResponseEntity.ok(all.stream()
                .filter(t -> canAccessVendorProduct(principal, t.getVendorProduct()))
                .toList());
    }

    @PostMapping("/replenishment/run")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<List<FreshReplenishmentSuggestion>> runReplenishment(
            @AuthenticationPrincipal UserPrincipal principal) {
        if (!isPlatformAdmin(principal)) {
            throw new AccessDeniedException("Only platform administrators can run global 1P replenishment");
        }
        return ResponseEntity.ok(stockService.runNightlyOnePReplenishment());
    }

    @GetMapping("/replenishment")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    @Transactional(readOnly = true)
    public ResponseEntity<List<FreshReplenishmentSuggestion>> getReplenishments(
            @AuthenticationPrincipal UserPrincipal principal) {
        List<FreshReplenishmentSuggestion> all = stockService.getOpenReplenishments();
        if (isPlatformAdmin(principal)) {
            return ResponseEntity.ok(all);
        }
        return ResponseEntity.ok(all.stream()
                .filter(s -> s.getCommunity() != null && inCallerSociety(principal, s.getCommunity().getId()))
                .toList());
    }

    private boolean canAccessVendorProduct(UserPrincipal principal, VendorProduct vp) {
        if (isPlatformAdmin(principal)) return true;
        if (principal == null || vp == null) return false;
        if (hasSocietyAdminRole(principal)) {
            return vp.getCommunity() != null && inCallerSociety(principal, vp.getCommunity().getId());
        }
        if (vp.getVendorUser() != null && Objects.equals(principal.getId(), vp.getVendorUser().getId())) {
            return true;
        }
        return vp.getVendor() != null && freshSecurity.isVendorStaff(principal, vp.getVendor().getId());
    }

    private static boolean isPlatformAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    private static boolean hasSocietyAdminRole(UserPrincipal principal) {
        return principal != null && principal.getAuthorities().stream().anyMatch(a ->
                "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_COMMUNITY_ADMIN".equals(a.getAuthority()));
    }

    private static boolean inCallerSociety(UserPrincipal principal, Long communityId) {
        return principal != null && communityId != null && Objects.equals(communityId, principal.getCommunityId());
    }
}
