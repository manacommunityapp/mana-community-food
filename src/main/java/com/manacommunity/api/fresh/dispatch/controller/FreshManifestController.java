package com.manacommunity.api.fresh.dispatch.controller;

import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryRoute;
import com.manacommunity.api.fresh.dispatch.model.FreshVendorPicklist;
import com.manacommunity.api.fresh.dispatch.service.FreshManifestEngineService;
import com.manacommunity.api.fresh.security.FreshFulfilmentAccess;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/fresh/manifests")
@RequiredArgsConstructor
public class FreshManifestController {

    private final FreshManifestEngineService manifestEngineService;
    private final FreshFulfilmentAccess access;

    private static boolean isAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    @PostMapping("/generate")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    public ResponseEntity<Map<String, Object>> generate(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now().plusDays(1);
        return ResponseEntity.ok(manifestEngineService.generateManifestsForDate(target));
    }

    @GetMapping("/picklists")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR')")
    public ResponseEntity<List<FreshVendorPicklist>> getPicklists(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now().plusDays(1);
        List<FreshVendorPicklist> picklists = manifestEngineService.getPicklistsForDate(target);
        if (!access.isPlatformAdmin(principal) && !isAdmin(principal)) {
            Set<Long> own = access.vendorIds(principal);
            picklists = picklists.stream().filter(p -> p.getVendor() != null && own.contains(p.getVendor().getId())).toList();
        }
        return ResponseEntity.ok(picklists);
    }

    @PutMapping("/picklists/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<FreshVendorPicklist> updatePicklist(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(manifestEngineService.updatePicklistItems(id, body.get("itemsJson")));
    }

    @GetMapping("/routes")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<List<FreshDeliveryRoute>> getRoutes(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now().plusDays(1);
        return ResponseEntity.ok(manifestEngineService.getRoutesForDate(target).stream()
                .filter(route -> access.isPlatformAdmin(principal) || (route.getCommunity() != null
                        && route.getCommunity().getId().equals(principal.getCommunityId())))
                .toList());
    }

    @PutMapping("/routes/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<FreshDeliveryRoute> updateRoute(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(manifestEngineService.updateDeliveryRouteStops(
                id, body.get("routeStopsJson"), body.get("runnerName")));
    }
}
